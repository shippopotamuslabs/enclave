package com.browntowndev.enclave.feature.chat.delegates

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.application.port.media.LiveVoiceEvent
import com.browntowndev.enclave.application.port.media.LiveVoiceSessionPort
import com.browntowndev.enclave.application.port.media.RealtimeAudioCapturePort
import com.browntowndev.enclave.application.port.media.RealtimeCaptureEvent
import com.browntowndev.enclave.application.port.media.RealtimeCaptureSessionInfo
import com.browntowndev.enclave.application.port.media.StreamingAudioConfig
import com.browntowndev.enclave.application.port.media.StreamingAudioPlayerPort
import com.browntowndev.enclave.application.port.repository.DenyAllowedExtractUrlStorePort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionController
import com.browntowndev.enclave.application.usecase.chat.LiveVoiceSessionOpenResult
import com.browntowndev.enclave.application.usecase.inference.ParseWebSearchResultUseCase
import com.browntowndev.enclave.application.usecase.inference.RegisterAllowedExtractUrlsUseCase
import com.browntowndev.enclave.application.usecase.inference.RequestOutboundToolConfirmationUseCase
import com.browntowndev.enclave.core.testing.FakeAllowedExtractUrlStore
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionResult
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEvent
import com.browntowndev.enclave.domain.model.telemetry.TraceSpan
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.FakeLiveVoiceSessionUseCase
import com.browntowndev.enclave.feature.chat.FakePersistVoiceTurnUseCase
import com.browntowndev.enclave.feature.chat.FakeVoiceChatAudioRoutePort
import com.browntowndev.enclave.feature.chat.LiveVoiceUiState
import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class LiveVoiceCoordinatorTest {
    private val liveVoiceSessionUseCase = FakeLiveVoiceSessionUseCase()
    private val persistVoiceTurnUseCase = FakePersistVoiceTurnUseCase()
    private val errorHandler = FakeViewModelErrorHandler()
    private val telemetry = FakeTelemetry()
    private val operationOutcomeEmitter =
        OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock(),
        )
    private val toolExecutorPort = FakeToolExecutor()
    private val voiceChatAudioRoute = FakeVoiceChatAudioRoutePort()

    private val liveVoiceAsset =
        LiveVoiceProviderAsset(
            id = LiveVoiceProviderId("lv-1"),
            displayName = "OpenAI RT",
            provider = ApiProvider.OPENAI,
            voiceName = "alloy",
            modelName = null,
            baseUrl = null,
            credentialAlias = "alias",
        )

    private val adoptedChatIds = mutableListOf<ChatId>()
    private val activeChatIdOwner =
        object : ActiveChatIdOwner {
            override fun adoptChatId(chatId: ChatId) {
                adoptedChatIds += chatId
            }

            override suspend fun ensurePersistedChatId(): ChatId = error("ensurePersistedChatId not expected in LiveVoiceCoordinatorTest")
        }
    private lateinit var fakeSession: FakeLiveVoiceSession
    private lateinit var fakeCapture: FakeRealtimeAudioCapture
    private lateinit var fakePlayer: FakeStreamingAudioPlayer
    private lateinit var coordinator: LiveVoiceCoordinator

    @BeforeEach
    fun setUp() {
        LiveVoiceCoordinator.sessionTeardownScopeOverride =
            CoroutineScope(UnconfinedTestDispatcher())
        LiveVoiceCoordinator.toolExecutionDispatcherOverride = UnconfinedTestDispatcher()

        adoptedChatIds.clear()
        fakeSession = FakeLiveVoiceSession()
        fakeCapture = FakeRealtimeAudioCapture()
        fakePlayer = FakeStreamingAudioPlayer()

        coordinator = buildCoordinator()
    }

    private fun buildCoordinator(
        controller: LiveVoiceSessionController = LiveVoiceSessionController(liveVoiceSessionUseCase),
        emitter: OperationOutcomeEmitter = operationOutcomeEmitter,
    ): LiveVoiceCoordinator =
        LiveVoiceCoordinator(
            liveVoiceSessionController = controller,
            persistVoiceTurnUseCase = persistVoiceTurnUseCase,
            captureRealtimeAudioUseCase = com.browntowndev.enclave.application.usecase.media.CaptureRealtimeAudioUseCase(fakeCapture),
            streamingAudioPlaybackUseCase = com.browntowndev.enclave.application.usecase.media.StreamingAudioPlaybackUseCase(fakePlayer),
            errorHandler = errorHandler,
            operationOutcomeEmitter = emitter,
            executeToolCallUseCase = com.browntowndev.enclave.application.usecase.inference.ExecuteToolCallUseCase(toolExecutorPort),
            voiceChatAudioRouteUseCase = com.browntowndev.enclave.application.usecase.media.VoiceChatAudioRouteUseCase(voiceChatAudioRoute),
            registerAllowedExtractUrlsUseCase = RegisterAllowedExtractUrlsUseCase(DenyAllowedExtractUrlStorePort),
            requestOutboundToolConfirmationUseCase = RequestOutboundToolConfirmationUseCase(DenyOutboundToolConfirmationPort),
            parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
            activeChatIdOwner = activeChatIdOwner,
            toolExecutionBannerCoordinator = ToolExecutionBannerCoordinator(),
        )

    /**
     * Emitter whose telemetry facade runs [onEmit] inside [Telemetry.emit],
     * before recording to the shared fake. Code there runs while the caller's
     * outcome emit is in flight, which simulates a new session starting during
     * the suspend-emit window.
     */
    private fun generationBumpingEmitter(onEmit: () -> Unit): OperationOutcomeEmitter {
        val gatingPort =
            object : Telemetry {
                override suspend fun emit(event: TelemetryEvent) {
                    if (event is OperationOutcome) onEmit()
                    telemetry.emit(event)
                }

                override suspend fun <T> trace(
                    span: TraceSpan,
                    block: suspend () -> T,
                ): T = telemetry.trace(span, block)
            }
        return OperationOutcomeEmitter(
            telemetry = gatingPort,
            clock = SystemClock(),
        )
    }

    @AfterEach
    fun tearDown() {
        LiveVoiceCoordinator.sessionTeardownScopeOverride = null
        LiveVoiceCoordinator.toolExecutionDispatcherOverride = null
    }

    private fun stubGeminiSession() {
        liveVoiceSessionUseCase.result =
            Result.success(
                LiveVoiceSessionOpenResult(
                    session = fakeSession,
                    asset =
                        LiveVoiceProviderAsset(
                            id = LiveVoiceProviderId("lv-gemini"),
                            displayName = "Gemini Live",
                            provider = ApiProvider.GOOGLE,
                            voiceName = "Puck",
                            modelName = null,
                            baseUrl = null,
                            credentialAlias = "alias",
                        ),
                ),
            )
    }

    private fun stubOpenSession() {
        liveVoiceSessionUseCase.result =
            Result.success(
                LiveVoiceSessionOpenResult(
                    session = fakeSession,
                    asset = liveVoiceAsset,
                ),
            )
    }

    private fun stubPersistVoiceTurn(
        chatId: ChatId?,
        userText: String,
        assistantText: String,
        resolvedChatId: ChatId = chatId ?: ChatId("c1"),
    ) {
        // The fake accepts every invocation; only the resolved chat id needs configuring.
        persistVoiceTurnUseCase.resultChatId = resolvedChatId
    }

    private fun verifyPersistVoiceTurn(
        chatId: ChatId?,
        userText: String,
        assistantText: String,
        exactly: Int = 1,
    ) {
        assertEquals(
            exactly,
            persistVoiceTurnUseCase.calls.count {
                it.chatId == chatId && it.userText == userText && it.assistantText == assistantText
            },
        )
    }

    private fun verifyNoPersistVoiceTurn() {
        assertTrue(persistVoiceTurnUseCase.calls.isEmpty())
    }

    @Test
    @DisplayName("LV-COORD-001: start transitions Idle → Connecting → Listening")
    fun lvCoord001_connectThenListen() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.state.test {
                assertEquals(LiveVoiceUiState.Idle, awaitItem())

                coordinator.start(scope, chatId = null)
                assertEquals(LiveVoiceUiState.Connecting, awaitItem())

                fakeSession.emit(LiveVoiceEvent.Connected)
                advanceUntilIdle()

                val listening = awaitItem() as LiveVoiceUiState.Listening
                assertFalse(listening.isMuted)
            }

            assertEquals(1, voiceChatAudioRoute.activateCount)
        }

    @Test
    @DisplayName("LV-COORD-002: assistant audio chunk enqueues playback and sets AssistantSpeaking")
    fun lvCoord002_assistantAudioChunk() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(9, 9)))
            advanceUntilIdle()

            assertEquals(1, fakePlayer.enqueuedChunks.size)
            assertArrayEquals(byteArrayOf(9, 9), fakePlayer.enqueuedChunks.single())
            assertTrue(fakePlayer.playbackStarted)
            assertTrue(coordinator.state.value is LiveVoiceUiState.AssistantSpeaking)
        }

    @Test
    @DisplayName("LV-COORD-003: server SpeechStarted during assistant speech triggers barge-in")
    fun lvCoord003_serverSpeechStartedTriggersBargeIn() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.SpeechStarted)
            advanceUntilIdle()

            assertTrue(fakePlayer.stopped)
            assertEquals(1, fakeSession.cancelAssistantResponseCount)
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
        }

    @Test
    @DisplayName("LV-COORD-003b: full-duplex SpeechStarted cancels assistant playback")
    fun lvCoord003b_fullDuplexSpeechStartedStopsPlayback() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.SpeechStarted)
            advanceUntilIdle()

            assertTrue(fakePlayer.stopped)
            assertEquals(1, fakeSession.cancelAssistantResponseCount)
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
        }

    @Test
    @DisplayName("LV-COORD-003c: local barge-in during assistant speech stops playback and sends audio")
    fun lvCoord003c_localBargeInStopsPlayback() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            assertTrue(fakeSession.sentAudio.isEmpty())

            emitLoudBargeInFrames(fakeCapture)
            advanceUntilIdle()

            assertTrue(fakePlayer.stopped)
            assertEquals(1, fakeSession.cancelAssistantResponseCount)
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
            assertTrue(fakeSession.sentAudio.isNotEmpty())
        }

    @Test
    @DisplayName("LV-COORD-004: mute pauses capture so no frames are sent")
    fun lvCoord004_mutePausesCapture() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            advanceUntilIdle()

            coordinator.toggleMute()
            fakeCapture.emit(byteArrayOf(7))
            advanceUntilIdle()

            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertTrue(listening.isMuted)
            assertTrue(fakeSession.sentAudio.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-005: end persists accumulated transcript turns")
    fun lvCoord005_endPersistsTurns() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(chatId = ChatId("c1"), userText = "hello", assistantText = "hi")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("hello"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("hi"))
            advanceUntilIdle()

            coordinator.end(scope)
            advanceUntilIdle()

            verifyPersistVoiceTurn(chatId = ChatId("c1"), userText = "hello", assistantText = "hi")
            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
        }

    @Test
    @DisplayName("LV-COORD-006: session-open failure surfaces as Error state")
    fun lvCoord006_sessionOpenFailure() =
        runTest {
            withRecordingDebugLog { logging ->
                liveVoiceSessionUseCase.result =
                    Result.failure(IllegalStateException("No Live Voice provider assigned."))
                val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

                coordinator.state.test {
                    skipItems(1)
                    coordinator.start(scope, chatId = null)
                    assertEquals(LiveVoiceUiState.Connecting, awaitItem())
                    assertEquals(
                        LiveVoiceUiState.Error("No Live Voice provider assigned."),
                        awaitItem(),
                    )
                }

                assertEquals(0, fakeCapture.captureEventsCallCount)

                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals("chat.livevoice.start", outcome.operationName.value)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
                // DebugLog sanitizes throwables (message gains a class prefix),
                // so assert on the scrubbed message containing the original.
                assertTrue(
                    logging.warningWithThrowableCalls.any { it.throwable.message?.contains("No Live Voice provider assigned.") == true },
                )
                assertTrue(errorHandler.handledRequests.isEmpty())
            }
        }

    @Test
    @DisplayName("LV-COORD-028: session-open typed failure maps errorType from cause")
    fun lvCoord028_sessionOpenTypedFailureMapsErrorType() =
        runTest {
            liveVoiceSessionUseCase.result =
                Result.failure(IllegalArgumentException("bad provider config"))
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            advanceUntilIdle()

            assertEquals(LiveVoiceUiState.Error("bad provider config"), coordinator.state.value)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.start", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-029: session-open throw emits one EXCEPTIONAL and no EXPECTED")
    fun lvCoord029_sessionOpenThrowEmitsExceptionalOnly() =
        runTest {
            val throwingController =
                object : LiveVoiceSessionController(liveVoiceSessionUseCase) {
                    override suspend fun open(): Result<LiveVoiceSessionOpenResult> =
                        throw IllegalStateException("open exploded")
                }
            coordinator = buildCoordinator(controller = throwingController)
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("chat.livevoice.start", request.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to start Live Voice", request.devMessage)
            assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-030: capture stream error emits one EXPECTED and surfaces Error")
    fun lvCoord030_captureErrorEmitsExpected() =
        runTest {
            withRecordingDebugLog { logging ->
                stubOpenSession()
                fakeCapture.failure = IllegalStateException("mic gone")
                val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

                coordinator.start(scope, chatId = null)
                fakeSession.emit(LiveVoiceEvent.Connected)
                advanceUntilIdle()

                assertEquals(LiveVoiceUiState.Error("mic gone"), coordinator.state.value)
                val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
                assertEquals("chat.livevoice.capture", outcome.operationName.value)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
                assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
                assertTrue(logging.warningWithThrowableCalls.any { it.throwable.message?.contains("mic gone") == true })
                assertTrue(logging.errorCalls.isEmpty())
                assertTrue(errorHandler.handledRequests.isEmpty())
            }
        }

    @Test
    @DisplayName("LV-COORD-031: cancel during capture emits no outcome")
    fun lvCoord031_cancelDuringCaptureStaysSilent() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            advanceUntilIdle()

            coordinator.cancel()
            advanceUntilIdle()

            assertTrue(errorHandler.handledRequests.isEmpty())
            assertTrue(telemetry.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
        }

    @Test
    @DisplayName("LV-COORD-032: stale session-open failure records outcome but dispatches no Failed")
    fun lvCoord032_staleOpenFailureRecordsOutcomeNoFailed() =
        runTest {
            lateinit var staleCoordinator: LiveVoiceCoordinator
            coordinator =
                buildCoordinator(
                    emitter =
                        generationBumpingEmitter {
                            staleCoordinator.sessionGeneration += 1
                            staleCoordinator.dispatchLiveVoiceUiEvent(LiveVoiceUiEvent.SessionStartRequested)
                        },
                )
            staleCoordinator = coordinator
            liveVoiceSessionUseCase.result =
                Result.failure(IllegalStateException("No Live Voice provider assigned."))
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            advanceUntilIdle()

            // The gating emit bumped the generation and started a new
            // session (Connecting) while the old failure was recording.
            // The old attempt's outcome is recorded, but its Failed
            // dispatch is skipped, so Connecting survives.
            assertEquals(LiveVoiceUiState.Connecting, coordinator.state.value)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.start", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-033: stale capture failure records outcome but dispatches no Failed and tears down nothing")
    fun lvCoord033_staleCaptureFailureRecordsOutcomeNoFailedOrTeardown() =
        runTest {
            lateinit var staleCoordinator: LiveVoiceCoordinator
            coordinator =
                buildCoordinator(
                    emitter =
                        generationBumpingEmitter {
                            staleCoordinator.sessionGeneration += 1
                            staleCoordinator.dispatchLiveVoiceUiEvent(LiveVoiceUiEvent.SessionStartRequested)
                        },
                )
            staleCoordinator = coordinator
            stubOpenSession()
            fakeCapture.failure = IllegalStateException("mic gone")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            advanceUntilIdle()

            // The gating emit bumped the generation and started a new
            // session (Connecting) while the old capture failure was
            // recording. The outcome is recorded, but no Failed is
            // dispatched and the new session is not torn down.
            assertEquals(LiveVoiceUiState.Connecting, coordinator.state.value)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.capture", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertFalse(fakeSession.closed)
            assertFalse(coordinator.isTearingDown)
            assertEquals(liveVoiceAsset, coordinator.currentAsset)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-034: router session error emits one EXPECTED outcome and Error state")
    fun lvCoord034_routerErrorEmitsSessionOutcome() =
        runTest {
            startActiveCoordinator()

            fakeSession.emit(LiveVoiceEvent.Error("provider exploded"))
            advanceUntilIdle()

            assertEquals(LiveVoiceUiState.Error("provider exploded"), coordinator.state.value)
            assertTrue(fakeSession.closed)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.session", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())

            // A second error for the torn-down session emits nothing more.
            fakeSession.emit(LiveVoiceEvent.Error("provider exploded again"))
            advanceUntilIdle()
            assertEquals(1, telemetry.emittedEvents.filterIsInstance<OperationOutcome>().size)
        }

    @Test
    @DisplayName("LV-COORD-035: router error after capture failure adds no second outcome")
    fun lvCoord035_routerErrorAfterCaptureFailureStaysSingle() =
        runTest {
            stubOpenSession()
            fakeCapture.failure = IllegalStateException("mic gone")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.Error("provider exploded"))
            advanceUntilIdle()

            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.capture", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-036: teardown close failure emits one EXPECTED teardown outcome")
    fun lvCoord036_teardownCloseFailureEmitsOutcome() =
        runTest {
            startActiveCoordinator()
            fakeSession.closeFailure = IllegalStateException("close boom")

            coordinator.cancel()
            advanceUntilIdle()

            assertTrue(fakeSession.closed)
            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.teardown", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-007: cancel closes session without persisting")
    fun lvCoord007_cancelDoesNotPersist() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("hi"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("hello"))
            advanceUntilIdle()

            coordinator.cancel()
            advanceUntilIdle()

            verifyNoPersistVoiceTurn()
            assertTrue(fakeSession.closed)
            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
        }

    @Test
    @DisplayName("LV-COORD-008: Delta appends caption, Done replaces caption")
    fun lvCoord008_deltaAppendsDoneReplaces() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.UserTranscriptDelta("turn on "))
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDelta("the lights"))
            advanceUntilIdle()

            val afterDeltas = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("turn on the lights", afterDeltas.userCaption)

            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("turn on the lights, please"))
            advanceUntilIdle()

            val afterDone = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("turn on the lights, please", afterDone.userCaption)
        }

    @Test
    @DisplayName("LV-COORD-009: half-duplex pauses mic upload during assistant speech without AEC")
    fun lvCoord009_halfDuplexPausesMicUploadDuringAssistantSpeech() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeCapture.emit(quietPcm16Frame())
            advanceUntilIdle()

            assertTrue(fakeSession.sentAudio.isEmpty())
        }

    @Test
    @DisplayName("LV-COORD-009b: full-duplex uploads mic during assistant speech when AEC is active")
    fun lvCoord009b_fullDuplexUploadsMicDuringAssistantSpeech() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeCapture.emit(quietPcm16Frame())
            advanceUntilIdle()

            assertTrue(fakeSession.sentAudio.isNotEmpty())
        }

    @Test
    @DisplayName("LV-COORD-010: player re-inits with capture session id for echo cancellation")
    fun lvCoord010_playerUsesCaptureSessionId() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(audioSessionId = 42, echoCancellationActive = true)
            advanceUntilIdle()

            assertEquals(42, fakePlayer.lastInitializedConfig?.audioSessionId)
            assertEquals(true, fakePlayer.lastInitializedConfig?.useVoiceCommunicationRoute)
        }

    @Test
    @DisplayName("LV-COORD-011: stale assistant chunks suppressed after barge-in until SpeechStopped")
    fun lvCoord011_staleAssistantChunksSuppressedAfterBargeIn() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            emitLoudBargeInFrames(fakeCapture)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(2)))
            advanceUntilIdle()

            assertEquals(1, fakePlayer.enqueuedChunks.size)
            assertFalse(fakePlayer.playbackStarted)

            fakeSession.emit(LiveVoiceEvent.SpeechStopped)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(3)))
            advanceUntilIdle()

            assertEquals(2, fakePlayer.enqueuedChunks.size)
            assertTrue(fakePlayer.playbackStarted)
        }

    @Test
    @DisplayName("LV-COORD-013: end during assistant playback tears down without enqueueing")
    fun lvCoord013_endDuringAssistantPlayback() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(chatId = null, userText = "", assistantText = "")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1, 2, 3, 4)))
            advanceUntilIdle()

            coordinator.end(scope)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(5, 6, 7, 8)))
            advanceUntilIdle()

            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
            assertEquals(1, fakePlayer.enqueuedChunks.size)
            assertTrue(fakePlayer.stopped)
            assertTrue(fakeSession.closed)
        }

    @Test
    @DisplayName("LV-COORD-014: end while enqueueChunk is in-flight stops player safely")
    fun lvCoord014_endWhileEnqueueInFlight() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(chatId = null, userText = "", assistantText = "partial")
            val slowPlayer = SlowFakeStreamingAudioPlayer()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator =
                LiveVoiceCoordinator(
                    liveVoiceSessionController = LiveVoiceSessionController(liveVoiceSessionUseCase),
                    persistVoiceTurnUseCase = persistVoiceTurnUseCase,
                    captureRealtimeAudioUseCase = com.browntowndev.enclave.application.usecase.media.CaptureRealtimeAudioUseCase(fakeCapture),
                    streamingAudioPlaybackUseCase = com.browntowndev.enclave.application.usecase.media.StreamingAudioPlaybackUseCase(slowPlayer),
                    errorHandler = errorHandler,
                    operationOutcomeEmitter = operationOutcomeEmitter,
                    executeToolCallUseCase = com.browntowndev.enclave.application.usecase.inference.ExecuteToolCallUseCase(toolExecutorPort),
                    voiceChatAudioRouteUseCase = com.browntowndev.enclave.application.usecase.media.VoiceChatAudioRouteUseCase(voiceChatAudioRoute),
                    registerAllowedExtractUrlsUseCase = RegisterAllowedExtractUrlsUseCase(DenyAllowedExtractUrlStorePort),
                    requestOutboundToolConfirmationUseCase = RequestOutboundToolConfirmationUseCase(DenyOutboundToolConfirmationPort),
                    parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                    activeChatIdOwner = activeChatIdOwner,
                    toolExecutionBannerCoordinator = ToolExecutionBannerCoordinator(),
                )

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("partial"))
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1, 2, 3, 4)))
            slowPlayer.awaitEnqueueEntered()
            assertEquals(1, slowPlayer.enqueuedChunks.size)

            coordinator.end(scope)
            slowPlayer.releaseBlockedEnqueue()
            advanceUntilIdle()

            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
            assertTrue(slowPlayer.stopped)
            assertEquals(1, slowPlayer.enqueuedChunks.size)
            assertTrue(fakeSession.closed)
        }

    @Test
    @DisplayName("LV-COORD-015: cancel during assistant playback tears down without late side effects")
    fun lvCoord015_cancelDuringAssistantPlayback() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(9)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("still talking"))
            advanceUntilIdle()

            coordinator.cancel()
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(8)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("more"))
            advanceUntilIdle()

            assertEquals(LiveVoiceUiState.Idle, coordinator.state.value)
            assertEquals(1, fakePlayer.enqueuedChunks.size)
            assertTrue(fakePlayer.stopped)
            verifyNoPersistVoiceTurn()
        }

    @Test
    @DisplayName("LV-COORD-016: assistant response complete persists turn and returns to Listening")
    fun lvCoord016_assistantResponseCompleteReturnsToListening() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(chatId = null, userText = "", assistantText = "Hi there")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("Hi there"))
            advanceUntilIdle()
            assertTrue(coordinator.state.value is LiveVoiceUiState.AssistantSpeaking)

            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("", listening.assistantCaption)
            verifyPersistVoiceTurn(chatId = null, userText = "", assistantText = "Hi there")
        }

    @Test
    @DisplayName("LV-COORD-018: benign cancellation error does not tear down session")
    fun lvCoord018_benignCancellationErrorIgnored() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeSession.emit(
                LiveVoiceEvent.Error("Cancellation failed: no active response found"),
            )
            advanceUntilIdle()

            assertTrue(coordinator.state.value is LiveVoiceUiState.AssistantSpeaking)
            assertFalse(fakeSession.closed)
        }

    @Test
    @DisplayName("LV-COORD-019: tail playback interrupt skips cancel when response already completed")
    fun lvCoord019_tailPlaybackInterruptSkipsCancel() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            assertTrue(fakePlayer.playbackStarted)
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)

            emitLoudBargeInFrames(fakeCapture)
            advanceUntilIdle()

            assertEquals(0, fakeSession.cancelAssistantResponseCount)
            assertTrue(fakePlayer.stopped)
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
        }

    @Test
    @DisplayName("LV-COORD-017: half-duplex resumes mic upload after assistant response completes")
    fun lvCoord017_halfDuplexResumesMicAfterAssistantComplete() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            advanceUntilIdle()

            fakeCapture.emit(quietPcm16Frame())
            advanceUntilIdle()
            assertTrue(fakeSession.sentAudio.isEmpty())

            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            fakeCapture.emit(quietPcm16Frame())
            advanceUntilIdle()

            assertTrue(fakeSession.sentAudio.isNotEmpty())
        }

    @Test
    @DisplayName("LV-COORD-012: assistant caption resets between turns")
    fun lvCoord012_assistantCaptionResetsBetweenTurns() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("Hello there"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            val afterUserTurn = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("", afterUserTurn.assistantCaption)

            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("Hi again"))
            advanceUntilIdle()

            val nextTurn = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("Hi again", nextTurn.assistantCaption)
        }

    @Test
    @DisplayName("LV-COORD-022: cumulative user transcript updates do not chunk into multiple messages")
    fun lvCoord022_cumulativeUserTranscriptDoesNotChunkPersist() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("I want you to"))
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("I want you to take on the persona"))
            fakeSession.emit(
                LiveVoiceEvent.UserTranscriptDone(
                    "I want you to take on the persona of a talking, yelling at their deadbeat boyfriend.",
                ),
            )
            advanceUntilIdle()

            verifyNoPersistVoiceTurn()

            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("Persona engaged."))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "I want you to take on the persona of a talking, yelling at their deadbeat boyfriend.",
                assistantText = "Persona engaged.",
            )
        }

    @Test
    @DisplayName("LV-COORD-021: local barge-in persists user turn and partial assistant transcript")
    fun lvCoord021_localBargeInPersistsPartialAssistantTurn() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "clean the fish",
                assistantText = "How to clean a fish",
            )
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("clean the fish"))
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("How to clean a fish"))
            advanceUntilIdle()

            emitLoudBargeInFrames(fakeCapture)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "clean the fish",
                assistantText = "How to clean a fish",
            )
            assertTrue(coordinator.state.value is LiveVoiceUiState.Listening)
        }

    @Test
    @DisplayName("LV-COORD-023: server SpeechStarted alone does not persist a partial assistant turn")
    fun lvCoord023_serverSpeechStartedDoesNotPersistPartialTurn() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("tell me a story"))
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("Once upon a time"))
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.SpeechStarted)
            advanceUntilIdle()

            verifyNoPersistVoiceTurn()
            assertTrue(fakePlayer.stopped)
        }

    @Test
    @DisplayName("LV-COORD-024: duplicate AssistantResponseComplete persists exactly one turn")
    fun lvCoord024_duplicateAssistantResponseCompletePersistsOnce() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "hello",
                assistantText = "full assistant reply",
            )
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("hello"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("full assistant reply"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "hello",
                assistantText = "full assistant reply",
            )
        }

    @Test
    @DisplayName("LV-COORD-026: late assistant events after barge-in persist do not create a second message")
    fun lvCoord026_lateEventsAfterBargeInPersistDoNotSplitTurn() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "clean the fish",
                assistantText = "How to clean a fish",
            )
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = false)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("clean the fish"))
            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(1)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("How to clean a fish"))
            advanceUntilIdle()

            emitLoudBargeInFrames(fakeCapture)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(byteArrayOf(2)))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("How to clean a fish completely"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "clean the fish",
                assistantText = "How to clean a fish",
            )
        }

    @Test
    @DisplayName("LV-COORD-027: assistant audio levels vary as chunk windows are drained")
    fun lvCoord027_assistantAudioLevelsVaryAcrossChunkWindows() =
        runTest {
            stubOpenSession()
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = null)
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            advanceUntilIdle()

            fakeSession.emit(LiveVoiceEvent.AssistantAudioChunk(mixedAssistantAudioChunk()))
            advanceUntilIdle()

            val initialLevel = (coordinator.state.value as LiveVoiceUiState.AssistantSpeaking).audioLevel
            assertTrue(initialLevel > 0.1f)

            fakeCapture.emit(quietPcm16Frame())
            advanceUntilIdle()

            val drainedLevel = (coordinator.state.value as LiveVoiceUiState.AssistantSpeaking).audioLevel
            assertTrue(drainedLevel < initialLevel)
        }

    @Test
    @DisplayName("LV-COORD-025: response complete waits for final assistant transcript before persisting")
    fun lvCoord025_responseCompleteWaitsForFinalTranscript() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "hello",
                assistantText = "final transcript",
            )
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("hello"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("final"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyNoPersistVoiceTurn()

            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("final transcript"))
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "hello",
                assistantText = "final transcript",
            )
        }

    @Test
    @DisplayName("LV-COORD-020: each completed assistant response persists its turn immediately")
    fun lvCoord020_persistsEachCompletedTurn() =
        runTest {
            stubOpenSession()
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "first question",
                assistantText = "first answer",
            )
            stubPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "second question",
                assistantText = "second answer",
            )
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("first question"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("first answer"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("second question"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("second answer"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "first question",
                assistantText = "first answer",
            )
            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "second question",
                assistantText = "second answer",
            )
        }


    @Test
    @DisplayName("LV-COORD-637: Gemini turns persist on turnComplete without a transcript-final event")
    fun lvCoord637_geminiTurnsPersistEachTurn() =
        runTest {
            stubGeminiSession()
            stubPersistVoiceTurn(chatId = ChatId("c1"), userText = "first question", assistantText = "first answer")
            stubPersistVoiceTurn(chatId = ChatId("c1"), userText = "second question", assistantText = "second answer")
            val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))

            coordinator.start(scope, chatId = ChatId("c1"))
            fakeSession.emit(LiveVoiceEvent.Connected)
            fakeCapture.emitSession(echoCancellationActive = true)
            // Gemini streams assistant transcript deltas and terminates the turn
            // with turnComplete (AssistantResponseComplete) — no TranscriptDone.
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("first question"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("first "))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("answer"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("second question"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDelta("second answer"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(chatId = ChatId("c1"), userText = "first question", assistantText = "first answer")
            verifyPersistVoiceTurn(chatId = ChatId("c1"), userText = "second question", assistantText = "second answer")
            assertEquals(2, persistVoiceTurnUseCase.calls.size)
        }

    private suspend fun TestScope.startActiveCoordinator(chatId: ChatId = ChatId("c1")): CoroutineScope {
        stubOpenSession()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        coordinator.start(scope, chatId)
        fakeSession.emit(LiveVoiceEvent.Connected)
        fakeCapture.emitSession(echoCancellationActive = true)
        advanceUntilIdle()
        return scope
    }

    private suspend fun TestScope.suspendToolExecutor(
        result: ToolExecutionResult = ToolExecutionResult(toolName = "web_search", resultJson = """{"results":[]}"""),
    ): Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>> {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        toolExecutorPort.behavior = {
            started.complete(Unit)
            gate.await()
            result
        }
        return started to gate
    }

    @Test
    @DisplayName("LV-TOOL-067")
    fun lvTool067_duplicateToolCallIdExecutesOnce() =
        runTest {
            toolExecutorPort.resultJson = """{"results":[]}"""
            startActiveCoordinator()

            val duplicateEvent =
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_dup",
                    name = "web_search",
                    argumentsJson = """{"query":"weather"}""",
                )
            fakeSession.emit(duplicateEvent)
            fakeSession.emit(duplicateEvent)
            advanceUntilIdle()

            assertEquals(1, toolExecutorPort.executedRequests.size)
            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertNull(listening.activeToolCallBanner)
        }

    @Test
    @DisplayName("LV-TOOL-060")
    fun lvTool060_happyPathToolExecution() =
        runTest {
            toolExecutorPort.resultJson = """{"results":[]}"""
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_1",
                    name = "web_search",
                    argumentsJson = """{"query":"test"}""",
                ),
            )
            advanceUntilIdle()

            assertEquals(
                listOf(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"test"}""",
                        provider = "OPENAI",
                        modelType = ModelType.LIVE_VOICE,
                        chatId = ChatId("c1"),
                    ),
                ),
                toolExecutorPort.executedRequests,
            )
            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            assertEquals(
                Triple("call_1", "web_search", """{"results":[]}"""),
                fakeSession.sendToolResultInvocations.single(),
            )
        }

    @Test
    @DisplayName("LV-TOOL-061")
    fun lvTool061_failureSendsErrorJsonStaysInSession() =
        runTest {
            toolExecutorPort.failure = RuntimeException("network down")
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_2",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            advanceUntilIdle()

            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            val resultJson = fakeSession.sendToolResultInvocations.single().third
            assertTrue(resultJson.contains("error"))
            assertTrue(resultJson.contains("network down"))
            assertFalse(coordinator.state.value is LiveVoiceUiState.Error)
            assertTrue(
                coordinator.state.value is LiveVoiceUiState.Listening ||
                    coordinator.state.value is LiveVoiceUiState.AssistantSpeaking,
            )
            val outcome = telemetry.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("chat.livevoice.tool", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    @DisplayName("LV-TOOL-062")
    fun lvTool062_bargeInCancelsInFlightToolJob() =
        runTest {
            val (started, _) = suspendToolExecutor()
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_3",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            started.await()
            fakeSession.emit(LiveVoiceEvent.SpeechStarted)
            advanceUntilIdle()

            assertTrue(fakeSession.sendToolResultInvocations.isEmpty())
        }

    @Test
    @DisplayName("LV-TOOL-063")
    fun lvTool063_teardownCancelsInFlightToolJob() =
        runTest {
            val (started, _) = suspendToolExecutor()
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_4",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            started.await()
            coordinator.cancel()
            advanceUntilIdle()

            assertTrue(fakeSession.sendToolResultInvocations.isEmpty())
        }

    @Test
    @DisplayName("LV-TOOL-064")
    fun lvTool064_endCancelsInFlightToolJob() =
        runTest {
            val (started, _) = suspendToolExecutor()
            val scope = startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_5",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            started.await()
            coordinator.end(scope)
            advanceUntilIdle()

            assertTrue(fakeSession.sendToolResultInvocations.isEmpty())
        }

    @Test
    @DisplayName("LV-TOOL-065")
    fun lvTool065_unknownToolBlockedByAllowlist() =
        runTest {
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_u",
                    name = "unknown_tool",
                    argumentsJson = "{}",
                ),
            )
            advanceUntilIdle()

            assertTrue(toolExecutorPort.executedRequests.isEmpty())
            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertNull(listening.activeToolCallBanner)
            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            val resultJson = fakeSession.sendToolResultInvocations.single().third
            assertTrue(resultJson.contains("tool_not_allowed"))
        }

    @Test
    @DisplayName("LV-TOOL-024")
    fun lvTool024_staleSessionGenerationSkipsSendToolResult() =
        runTest {
            val (started, gate) = suspendToolExecutor(
                ToolExecutionResult(toolName = "web_search", resultJson = """{"ok":true}"""),
            )
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_6",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            started.await()
            coordinator.cancel()
            gate.complete(Unit)
            advanceUntilIdle()

            assertTrue(fakeSession.sendToolResultInvocations.isEmpty())
        }

    @Test
    @DisplayName("LV-TOOL-066")
    fun lvTool066_toolWithoutDisplayNameUsesFallbackBannerLabel() =
        runTest {
            assertNull(ToolDefinition.MANAGE_MEMORIES.displayName)
            val (started, gate) =
                suspendToolExecutor(
                    ToolExecutionResult(toolName = "manage_memories", resultJson = "{}"),
                )
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_mm",
                    name = "manage_memories",
                    argumentsJson = """{"action":"search"}""",
                ),
            )
            started.await()
            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals("Memories", listening.activeToolCallBanner?.label)

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            val finalListening = coordinator.state.value as LiveVoiceUiState.Listening
            assertNull(finalListening.activeToolCallBanner)
        }

    @Test
    @DisplayName("LV-TOOL-070")
    fun lvTool070_activeToolCallBannerLifecycle() =
        runTest {
            assertEquals("Searching the web...", ToolDefinition.WEB_SEARCH.displayName)
            val (started, gate) = suspendToolExecutor()
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_1",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            started.await()
            val listening = coordinator.state.value as LiveVoiceUiState.Listening
            assertEquals(ToolCallBannerKind.SEARCH, listening.activeToolCallBanner?.kind)
            assertEquals("Web search", listening.activeToolCallBanner?.label)

            gate.complete(Unit)
            advanceUntilIdle()

            val cleared = coordinator.state.value as LiveVoiceUiState.Listening
            assertNull(cleared.activeToolCallBanner)
        }

    @Test
    @DisplayName("LV-TOOL-072")
    fun lvTool072_searchToolSourcesPersistedWithVoiceTurn() =
        runTest {
            val searchResultJson =
                """
                {
                  "results": [
                    {
                      "title": "Example",
                      "url": "https://example.com",
                      "content": "Example content",
                      "score": 0.95
                    }
                  ]
                }
                """.trimIndent()
            toolExecutorPort.resultJson = searchResultJson
            val scope = startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_sources",
                    name = "web_search",
                    argumentsJson = """{"query":"latest news"}""",
                ),
            )
            fakeSession.emit(LiveVoiceEvent.UserTranscriptDone("latest news"))
            fakeSession.emit(LiveVoiceEvent.AssistantTranscriptDone("here is what I found"))
            fakeSession.emit(LiveVoiceEvent.AssistantResponseComplete)
            advanceUntilIdle()

            verifyPersistVoiceTurn(
                chatId = ChatId("c1"),
                userText = "latest news",
                assistantText = "here is what I found",
            )
            val persistedSources =
                persistVoiceTurnUseCase.calls
                    .single { it.userText == "latest news" && it.assistantText == "here is what I found" }
                    .webSearchSources
            assertEquals(1, persistedSources.size)
            assertEquals("https://example.com", persistedSources.single().url)
            assertEquals("Example", persistedSources.single().title)
            coordinator.end(scope)
            advanceUntilIdle()
        }

    @Test
    @DisplayName("LV-TOOL-MUT-007")
    fun lvToolMut007_toolFailureMustNotSetSessionError() =
        runTest {
            toolExecutorPort.failure = IllegalStateException("executor broken")
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_7",
                    name = "web_search",
                    argumentsJson = "{}",
                ),
            )
            advanceUntilIdle()

            assertFalse(
                coordinator.state.value is LiveVoiceUiState.Error &&
                    (coordinator.state.value as LiveVoiceUiState.Error).message == "executor broken",
            )
            assertEquals(1, fakeSession.sendToolResultInvocations.size)
            assertTrue(fakeSession.sendToolResultInvocations.single().third.contains("error"))
        }

    private class FakeLiveVoiceSession : LiveVoiceSessionPort {
        private val eventsFlow = MutableSharedFlow<LiveVoiceEvent>(extraBufferCapacity = 16)
        val sentAudio = mutableListOf<ByteArray>()
        val sendToolResultInvocations = mutableListOf<Triple<String, String, String>>()
        var closed = false
        var closeFailure: Throwable? = null
        var cancelAssistantResponseCount = 0

        suspend fun emit(event: LiveVoiceEvent) {
            eventsFlow.emit(event)
        }

        override fun events(): Flow<LiveVoiceEvent> = eventsFlow.asSharedFlow()

        override suspend fun sendAudio(pcm16: ByteArray) {
            sentAudio.add(pcm16)
        }

        override suspend fun commitTurn() = Unit

        override suspend fun cancelAssistantResponse() {
            cancelAssistantResponseCount += 1
        }

        override suspend fun close() {
            closed = true
            closeFailure?.let { throw it }
        }

        override suspend fun sendToolResult(
            callId: String,
            name: String,
            resultJson: String,
        ) {
            sendToolResultInvocations.add(Triple(callId, name, resultJson))
        }
    }

    private class FakeRealtimeAudioCapture : RealtimeAudioCapturePort {
        private val events = MutableSharedFlow<RealtimeCaptureEvent>(extraBufferCapacity = 32)
        var captureEventsCallCount = 0
        var failure: Throwable? = null

        override fun captureEvents(sampleRate: Int): Flow<RealtimeCaptureEvent> {
            captureEventsCallCount += 1
            failure?.let { error ->
                return flow { throw error }
            }
            return events.asSharedFlow()
        }

        suspend fun emitSession(
            audioSessionId: Int = 1,
            echoCancellationActive: Boolean,
        ) {
            events.emit(
                RealtimeCaptureEvent.SessionStarted(
                    RealtimeCaptureSessionInfo(
                        audioSessionId = audioSessionId,
                        isEchoCancellationActive = echoCancellationActive,
                    ),
                ),
            )
        }

        suspend fun emit(frame: ByteArray) {
            events.emit(RealtimeCaptureEvent.Pcm16Frame(frame))
        }
    }

    private open class FakeStreamingAudioPlayer : StreamingAudioPlayerPort {
        val enqueuedChunks = mutableListOf<ByteArray>()
        var stopped = false
        var playbackStarted = false
        var lastInitializedConfig: StreamingAudioConfig? = null

        override suspend fun initialize(config: StreamingAudioConfig) {
            lastInitializedConfig = config
            stopped = false
        }

        override suspend fun enqueueChunk(audioChunk: ByteArray) {
            enqueuedChunks.add(audioChunk)
        }

        override fun startPlayback() {
            playbackStarted = true
        }

        override fun stop() {
            stopped = true
            playbackStarted = false
        }

        override fun isInitialized(): Boolean = true
    }

    private class SlowFakeStreamingAudioPlayer : FakeStreamingAudioPlayer() {
        private val enqueueEntered = CompletableDeferred<Unit>()
        private val releaseEnqueue = CompletableDeferred<Unit>()

        override suspend fun enqueueChunk(audioChunk: ByteArray) {
            enqueuedChunks.add(audioChunk)
            enqueueEntered.complete(Unit)
            releaseEnqueue.await()
        }

        suspend fun awaitEnqueueEntered() {
            enqueueEntered.await()
        }

        fun releaseBlockedEnqueue() {
            releaseEnqueue.complete(Unit)
        }
    }

    private companion object {
        private const val LOUD_SAMPLE = 12_000
        private const val QUIET_SAMPLE = 100

        fun mixedAssistantAudioChunk(): ByteArray {
            val loud = loudPcm16Frame()
            val quiet = quietPcm16Frame()
            val chunk = ByteArray(1920)
            for (index in chunk.indices) {
                chunk[index] = if (index < 960) loud[index % loud.size] else quiet[index % quiet.size]
            }
            return chunk
        }

        fun loudPcm16Frame(): ByteArray {
            val low = (LOUD_SAMPLE and 0xFF).toByte()
            val high = ((LOUD_SAMPLE shr 8) and 0xFF).toByte()
            return byteArrayOf(low, high, low, high)
        }

        suspend fun emitLoudBargeInFrames(
            fakeCapture: FakeRealtimeAudioCapture,
            frameCount: Int = 3,
        ) {
            repeat(frameCount) {
                fakeCapture.emit(loudPcm16Frame())
            }
        }

        private fun quietPcm16Frame(): ByteArray {
            val low = (QUIET_SAMPLE and 0xFF).toByte()
            val high = ((QUIET_SAMPLE shr 8) and 0xFF).toByte()
            return byteArrayOf(low, high, low, high)
        }
    }

    @Test
    @DisplayName("LV-TOOL-073: non-allowlisted built-in tools like generate_image and start_artifact are rejected")
    fun lvTool073_disallowedBuiltinToolsRejected() =
        runTest {
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_img",
                    name = ToolDefinition.GENERATE_IMAGE.name,
                    argumentsJson = """{"prompt":"secret"}""",
                ),
            )
            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "call_art",
                    name = ToolDefinition.START_ARTIFACT.name,
                    argumentsJson = """{"title":"doc"}""",
                ),
            )
            advanceUntilIdle()

            assertTrue(toolExecutorPort.executedRequests.isEmpty())
            assertEquals(2, fakeSession.sendToolResultInvocations.size)
            assertTrue(fakeSession.sendToolResultInvocations.all { it.third.contains("tool_not_allowed") })
        }

    @Test
    @DisplayName("LV-TOOL-074: tainted live voice session requires outbound confirmation and honors decline vs approve")
    fun lvTool074_taintedSessionRequiresOutboundConfirmation() =
        runTest {
            var nextDecision = false
            val confirmationRequested = mutableListOf<String>()
            val confirmationPort =
                object : OutboundToolConfirmationPort {
                    override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> = MutableStateFlow(null)

                    override suspend fun requestConfirmation(
                        chatId: ChatId?,
                        toolName: String,
                    ): Boolean {
                        confirmationRequested += toolName
                        return nextDecision
                    }

                    override fun resolve(
                        requestId: String,
                        approved: Boolean,
                    ) = Unit
                }
            val urlStore = FakeAllowedExtractUrlStore()
            coordinator =
                LiveVoiceCoordinator(
                    liveVoiceSessionController = LiveVoiceSessionController(liveVoiceSessionUseCase),
                    persistVoiceTurnUseCase = persistVoiceTurnUseCase,
                    captureRealtimeAudioUseCase = com.browntowndev.enclave.application.usecase.media.CaptureRealtimeAudioUseCase(fakeCapture),
                    streamingAudioPlaybackUseCase = com.browntowndev.enclave.application.usecase.media.StreamingAudioPlaybackUseCase(fakePlayer),
                    errorHandler = errorHandler,
                    operationOutcomeEmitter = operationOutcomeEmitter,
                    executeToolCallUseCase = com.browntowndev.enclave.application.usecase.inference.ExecuteToolCallUseCase(toolExecutorPort),
                    voiceChatAudioRouteUseCase = com.browntowndev.enclave.application.usecase.media.VoiceChatAudioRouteUseCase(voiceChatAudioRoute),
                    registerAllowedExtractUrlsUseCase = RegisterAllowedExtractUrlsUseCase(urlStore),
                    requestOutboundToolConfirmationUseCase = RequestOutboundToolConfirmationUseCase(confirmationPort),
                    parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                    activeChatIdOwner = activeChatIdOwner,
                    toolExecutionBannerCoordinator = ToolExecutionBannerCoordinator(),
                )
            toolExecutorPort.resultJson = """{"ok":true}"""
            startActiveCoordinator()

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "c_search",
                    name = ToolDefinition.WEB_SEARCH.name,
                    argumentsJson = """{"query":"test"}""",
                ),
            )
            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "c_vault",
                    name = ToolDefinition.SEARCH_CHAT_HISTORY.name,
                    argumentsJson = """{"query":"private"}""",
                ),
            )
            advanceUntilIdle()
            assertTrue(confirmationRequested.isEmpty())

            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "c_extract_deny",
                    name = ToolDefinition.WEB_EXTRACT.name,
                    argumentsJson = """{"urls":["https://example.com"]}""",
                ),
            )
            advanceUntilIdle()
            assertEquals(listOf(ToolDefinition.WEB_EXTRACT.name), confirmationRequested)
            assertEquals(2, toolExecutorPort.executedRequests.size)
            assertTrue(fakeSession.sendToolResultInvocations.last().third.contains("outbound_tool_blocked"))

            nextDecision = true
            fakeSession.emit(
                LiveVoiceEvent.ToolCallRequested(
                    callId = "c_extract_allow",
                    name = ToolDefinition.WEB_EXTRACT.name,
                    argumentsJson = """{"urls":["https://example.com"]}""",
                ),
            )
            advanceUntilIdle()
            assertEquals(3, toolExecutorPort.executedRequests.size)
            assertEquals("""{"ok":true}""", fakeSession.sendToolResultInvocations.last().third)
        }
}