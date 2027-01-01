package com.browntowndev.enclave.feature.chat.service

import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.util.SystemClock

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.NoopOnDeviceInferenceCancellationPort
import com.browntowndev.enclave.application.usecase.chat.CancelChatInferenceUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.services.chat.DirectChatInferenceExecutor
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManagerImpl
import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeInferenceFactory
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMediaToolDefinitionFactoryPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakePromptComposer
import com.browntowndev.enclave.core.testing.FakeSearchIntentClassifier
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FatalTestError
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.telemetry.SpanKind
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Exercises [ChatInferenceService] without Hilt component creation (feature module has no
 * @HiltAndroidApp). Dependencies are injected manually; [ChatInferenceService.onCreate] is not
 * invoked because it triggers Hilt injection.
 *
 * ENC-28: all Enclave ports are :core:support:testing fakes and the progress persister,
 * rehydrator, and request preparer are the real objects wired over those fakes.
 * Session behavior is asserted through its observable effects: the snapshots the
 * service publishes for every applied state, the messages persisted into the
 * fake repositories on terminal states, and the URL tracker's clears.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatInferenceServiceTest {
    companion object {
        private const val COMPLETION_NOTIFICATION_ID = 1002
        private const val ONGOING_NOTIFICATION_ID = 1001
    }

    private lateinit var service: ChatInferenceService
    private val testDispatcher = StandardTestDispatcher()

    private val inferenceFactory = FakeInferenceFactory()
    private val telemetry = FakeTelemetry()
    private val llm = inferenceFactory.llm
    private val activeModelProvider = FakeActiveModelProvider()
    private val messageRepository = FakeMessagePort()
    private val settingsRepository = FakeSettingsPort()
    private val entitlementPort = FakeEntitlementPort()
    private val memoriesRepository = FakeMemoriesPort()
    private val embeddingEnginePort = FakeEmbeddingEngine()
    private val promptComposer = FakePromptComposer()
    private val searchIntentClassifier = FakeSearchIntentClassifier()
    private val toolExecutor = FakeToolExecutor()
    private val activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort()
    private val defaultModelRepository = FakeDefaultModelPort()
    private val mediaProviderRepository = FakeMediaProviderPort()
    private val mediaToolDefinitionFactoryPort = FakeMediaToolDefinitionFactoryPort()
    private val getProviderCapabilitiesUseCase = GetProviderCapabilitiesUseCase()
    private val extractedUrlTracker = FakeExtractedUrlTracker()
    private val chatRepository = FakeChatPort()
    private val turnSessionClock = TestClock()
    private val turnSessionFactory =
        TurnSessionFactory(
            chatPort = chatRepository,
            snapshotPort = activeChatTurnSnapshotPort,
            clock = turnSessionClock,
            embeddingEngine = embeddingEnginePort,
            messagePort = messageRepository,
            extractedUrlTracker = extractedUrlTracker,
        )
    private val turnSessionRegistry = TurnSessionRegistry()
    private val monotonicToolActivation = FakeMonotonicToolActivationPort()
    private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort
    private val inferenceLockManager = InferenceLockManagerImpl()

    @BeforeEach
    fun setUp() {
        service = ChatInferenceService()

        val baseContext = RuntimeEnvironment.getApplication()
        val attachBaseContextMethod =
            android.content.ContextWrapper::class.java.getDeclaredMethod(
                "attachBaseContext",
                Context::class.java,
            )
        attachBaseContextMethod.isAccessible = true
        attachBaseContextMethod.invoke(service, baseContext)

        service.directChatInferenceExecutor =
            DirectChatInferenceExecutor(
                inferenceFactory,
                activeModelProvider,
                messageRepository,
                settingsRepository,
                entitlementPort,
                memoriesRepository,
                embeddingEnginePort,
                promptComposer,
                defaultModelRepository,
                mediaProviderRepository,
                mediaToolDefinitionFactoryPort,
                getProviderCapabilitiesUseCase,
                searchIntentClassifier = searchIntentClassifier,
                toolExecutor = toolExecutor,
                ioDispatcher = testDispatcher,
                monotonicToolActivation = monotonicToolActivation,
                committedInferencePrompts = committedInferencePrompts,
                onDeviceInferenceCancellation = NoopOnDeviceInferenceCancellationPort,
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                clock = SystemClock(),)
        service.turnSessionFactory = turnSessionFactory
        service.turnSessionRegistry = turnSessionRegistry
        service.telemetry = telemetry
        service.cancelChatInferenceUseCase = CancelChatInferenceUseCase(NoopOnDeviceInferenceCancellationPort, inferenceLockManager)

        val scopeField = ChatInferenceService::class.java.getDeclaredField("serviceScope")
        scopeField.isAccessible = true
        scopeField.set(service, CoroutineScope(testDispatcher + SupervisorJob()))

        val channelsMethod = ChatInferenceService::class.java.getDeclaredMethod("createNotificationChannels")
        channelsMethod.isAccessible = true
        channelsMethod.invoke(service)

        activeModelProvider.configuration =
            ActiveModelConfiguration(
                modelId = "test-model",
                id = LocalModelConfigurationId("fast"),
                isLocal = true,
                name = "Fast",
                systemPrompt = "System",
                temperature = 0.7,
                topK = 40,
                topP = 0.9,
                maxTokens = 100,
                minP = 0.0,
                repetitionPenalty = 1.0,
                contextWindow = 4096,
                thinkingEnabled = false,
                isMultimodal = false,
            )
        promptComposer.resultOverride = "composed-prompt"
    }

    @AfterEach
    fun tearDown() {
        if (!::service.isInitialized) return
        // ENC-221: no coroutine launched on the test-replaced scope may leak
        // into the next test. Cancel the scope's job, then drain the test
        // scheduler so every outstanding child finishes cancelling here.
        val scopeField = ChatInferenceService::class.java.getDeclaredField("serviceScope")
        scopeField.isAccessible = true
        val replacedScope = scopeField.get(service) as CoroutineScope
        replacedScope.coroutineContext[Job]?.cancel()
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun startIntent(
        userHasImage: Boolean = false,
        modelTypeName: String = ModelType.DEFAULT.name,
    ): Intent =
        Intent(ChatInferenceService.ACTION_START).apply {
            putExtra(ChatInferenceService.EXTRA_PROMPT, "test-prompt")
            putExtra(ChatInferenceService.EXTRA_USER_MESSAGE_ID, "u1")
            putExtra(ChatInferenceService.EXTRA_ASSISTANT_MESSAGE_ID, "a1")
            putExtra(ChatInferenceService.EXTRA_CHAT_ID, "chat-1")
            putExtra(ChatInferenceService.EXTRA_USER_HAS_IMAGE, userHasImage)
            putExtra(ChatInferenceService.EXTRA_MODEL_TYPE, modelTypeName)
        }

    private fun processLifecycleRegistry(): LifecycleRegistry = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry

    private fun shadowNotificationManager(): ShadowNotificationManager {
        val notificationManager =
            RuntimeEnvironment.getApplication().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return Shadows.shadowOf(notificationManager)
    }

    /** Snapshots of the assistant message (a1) from every state the service applied, in order. */
    private fun assistantSnapshots(): List<MessageSnapshot> =
        activeChatTurnSnapshotPort.publishes.mapNotNull { it.second.messages[MessageId("a1")] }

    @Test
    @DisplayName("CIS1: Plain success path applies Finished state")
    fun plainSuccessPathAppliesFinishedState() =
        runTest(testDispatcher) {
            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            assertTrue(llm.recordedPrompts.isNotEmpty(), "expected sendPrompt to be called")
            assertEquals(
                1,
                assistantSnapshots().count { it.isComplete },
                "expected exactly one terminal (Finished) state applied; snapshots=${assistantSnapshots()}",
            )
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any {
                    it.messageId == MessageId("a1") && it.messageState == MessageState.COMPLETE
                },
                "expected the finished assistant message persisted; calls=${chatRepository.persistTurnMessagesCalls}",
            )
            // Row 16 (as far as the current projector allows): the terminal
            // write landed in the repository the projector reads from.
            val stored = chatRepository.messages().single { it.id == MessageId("a1") }
            assertEquals(MessageState.COMPLETE, stored.messageState)
            // ENC-1294: the turn ran inside one AGENT_TURN span.
            assertEquals(listOf(SpanKind.AGENT_TURN), telemetry.tracedSpans.map { it.kind })
        }

    @Test
    @DisplayName("CIS2: userHasImage emits Processing before stream")
    fun cis2_userHasImageEmitsProcessingBeforeStream() =
        runTest(testDispatcher) {
            // Hold the stream at the image-processing seam so the test can
            // advance the shared clock after the start publish claims its
            // coalescing slot and before the stream runs.
            val streamGate = CompletableDeferred<Unit>()
            llm.promptFlowOverride =
                flow {
                    streamGate.await()
                    emit(InferenceEvent.Finished(ModelType.DEFAULT))
                }
            service.onStartCommand(startIntent(userHasImage = true), 0, 1)
            runCurrent()
            turnSessionClock.advanceTime(SNAPSHOT_COALESCE_WINDOW_MS)
            streamGate.complete(Unit)
            advanceUntilIdle()

            val snapshots = assistantSnapshots()
            assertTrue(snapshots.isNotEmpty(), "expected at least one applied state")
            // TurnSession.start publishes the LOADING snapshot first; the
            // executor's Processing state for the image path follows it.
            assertEquals(
                MessageState.ENGINE_LOADING,
                snapshots.first().messageState,
                "first published state should be EngineLoading from session start",
            )
            // With the clock advanced past the coalesce window, a
            // PROCESSING snapshot appears before the terminal COMPLETE one.
            val processingIndex = snapshots.indexOfFirst { it.messageState == MessageState.PROCESSING }
            assertTrue(processingIndex >= 0, "expected a PROCESSING snapshot; snapshots=$snapshots")
            val terminal = snapshots.last()
            assertTrue(terminal.isComplete, "expected terminal snapshot last; snapshots=$snapshots")
            assertEquals(MessageState.COMPLETE, terminal.messageState)
            assertTrue(
                processingIndex < snapshots.lastIndex,
                "PROCESSING should appear before the terminal snapshot; snapshots=$snapshots",
            )
        }

    @Test
    @DisplayName("CIS5: ACTION_STOP while job active defers stopSelf to finally block")
    fun cis5_actionStopWhileJobActiveUsesFinallyStopSelf() =
        runTest(testDispatcher) {
            val streamStarted = CompletableDeferred<Unit>()
            llm.promptFlowOverride =
                flow {
                    streamStarted.complete(Unit)
                    awaitCancellation()
                }

            service.onStartCommand(startIntent(), 0, 1)
            streamStarted.await()
            runCurrent()

            service.onStartCommand(
                Intent(ChatInferenceService.ACTION_STOP),
                0,
                2,
            )
            advanceUntilIdle()

            assertTrue(shadowOf(service).isStoppedBySelf)
            assertEquals(1, shadowOf(service).stopSelfId)
        }

    @Test
    @DisplayName("CIS3: ACTION_START invokes startForeground for ongoing notification")
    fun cis3_actionStartInvokesStartForeground() =
        runTest(testDispatcher) {
            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            assertEquals(ONGOING_NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
        }

    @Test
    @DisplayName("CIS4: maybeShowCompletionNotification posts when app is backgrounded")
    fun cis4_showsCompletionNotificationWhenBackgrounded() =
        runTest(testDispatcher) {
            val lifecycle = processLifecycleRegistry()
            val previousState = lifecycle.currentState
            try {
                lifecycle.currentState = Lifecycle.State.CREATED

                service.onStartCommand(startIntent(), 0, 1)
                advanceUntilIdle()

                val shadowNm = shadowNotificationManager()
                assertTrue(
                    shadowNm.getNotification(COMPLETION_NOTIFICATION_ID) != null,
                    "expected completion notification when ProcessLifecycleOwner is below STARTED",
                )
            } finally {
                lifecycle.currentState = previousState
            }
        }

    @Test
    @DisplayName("CIS4: completion notification skipped when app is foregrounded")
    fun cis4_skipsCompletionNotificationWhenForegrounded() =
        runTest(testDispatcher) {
            val lifecycle = processLifecycleRegistry()
            val previousState = lifecycle.currentState
            try {
                lifecycle.currentState = Lifecycle.State.RESUMED

                service.onStartCommand(startIntent(), 0, 1)
                advanceUntilIdle()

                val shadowNm = shadowNotificationManager()
                assertEquals(
                    null,
                    shadowNm.getNotification(COMPLETION_NOTIFICATION_ID),
                    "completion notification should be skipped when app is foregrounded",
                )
            } finally {
                lifecycle.currentState = previousState
            }
        }

    @Test
    @DisplayName("Scenario 3.1: Token Streaming Event Dispatch maps thinking and text events")
    fun testTokenStreamingEventDispatch() =
        runTest(testDispatcher) {
            llm.eventsToEmit =
                listOf(
                    InferenceEvent.Thinking("Thinking chunk", ModelType.DEFAULT),
                    InferenceEvent.PartialResponse("Response text", ModelType.DEFAULT),
                    InferenceEvent.Finished(ModelType.DEFAULT),
                )

            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            assertTrue(activeChatTurnSnapshotPort.publishes.isNotEmpty(), "expected snapshots published")
            assertEquals(1, assistantSnapshots().count { it.isComplete })
        }

    @Test
    @DisplayName("Scenario 3.2: Rehydration Failure Resilience continues generation")
    fun testRehydrationFailureResilience() =
        runTest(testDispatcher) {
            messageRepository.getMessagesForChatFailure = RuntimeException("DB offline")

            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            assertTrue(llm.recordedPrompts.isNotEmpty(), "expected sendPrompt to be called")
            assertEquals(1, assistantSnapshots().count { it.isComplete })
        }

    @Test
    @DisplayName("Scenario 3.4: Decrypt Exception publishes failure state")
    fun testDecryptExceptionPublishesFailureState() =
        runTest(testDispatcher) {
            inferenceFactory.invocationFailure =
                ActiveModelConfigurationDecryptException(
                    ModelType.DEFAULT,
                    "Decrypt key error",
                )

            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            assertTrue(llm.recordedPrompts.isEmpty(), "generation must not start on decrypt failure")
            assertTrue(
                extractedUrlTracker.clearCount >= 1,
                "expected the Failed terminal state to be applied (terminal persist clears the tracker)",
            )
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any { it.messageId == MessageId("a1") },
                "expected the failed assistant message persisted; calls=${chatRepository.persistTurnMessagesCalls}",
            )
        }

    @Test
    @DisplayName("Scenario 3.5: Job Cancellation Cleanup flushes state to db")
    fun testJobCancellationCleanupFlushesState() =
        runTest(testDispatcher) {
            val blockStarted = CompletableDeferred<Unit>()
            inferenceFactory.onEntered = { blockStarted.complete(Unit) }
            llm.promptFlowOverride =
                flow {
                    emit(InferenceEvent.PartialResponse("partial", ModelType.DEFAULT))
                    awaitCancellation()
                }

            service.onStartCommand(startIntent(), 0, 1)
            blockStarted.await()

            service.onStartCommand(Intent(ChatInferenceService.ACTION_STOP), 0, 2)
            advanceUntilIdle()

            // TurnSession.execute settles the cancelled turn: the incomplete
            // assistant message lands in the repository via that settle.
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any { it.messageId == MessageId("a1") },
                "expected the cancelled assistant message flushed to the repository; calls=${chatRepository.persistTurnMessagesCalls}",
            )
            assertTrue(extractedUrlTracker.clearCount >= 1)
        }

    @Test
    @DisplayName("E8 service driver: stream ending without a terminal settles Failed")
    fun streamEndingWithoutTerminalSettlesFailed() =
        runTest(testDispatcher) {
            llm.promptFlowOverride =
                flow {
                    emit(InferenceEvent.PartialResponse("partial", ModelType.DEFAULT))
                    // Stream completes with no Finished/Failed event.
                }

            service.onStartCommand(startIntent(), 0, 1)
            advanceUntilIdle()

            // Exactly one terminal publish. ENC-1194 slice G: a stream that
            // ends without a terminal settles Failed, so the row persists
            // durably as FAILED with TRANSPORT_FAILURE instead of COMPLETE.
            assertEquals(1, assistantSnapshots().count { it.isComplete })
            val stored = chatRepository.messages().single { it.id == MessageId("a1") }
            assertEquals(MessageState.FAILED, stored.messageState)
            assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE.name, stored.failureKind)
            assertTrue(
                chatRepository.persistTurnMessagesCalls.flatten().any { it.messageId == MessageId("a1") },
                "expected the stream-ended turn persisted; calls=${chatRepository.persistTurnMessagesCalls}",
            )
        }

    @Test
    @DisplayName("Driver Error failure log carries the settled session correlationId")
    fun driverErrorLogCarriesSettledCorrelationId() =
        runTest(testDispatcher) {
            withRecordingDebugLog { logging ->
                llm.promptFlowOverride =
                    flow {
                        emit(InferenceEvent.PartialResponse("partial", ModelType.DEFAULT))
                        throw FatalTestError(1)
                    }

                service.onStartCommand(startIntent(), 0, 1)
                advanceUntilIdle()

                val terminal = assistantSnapshots().last { it.isComplete }
                val settledCorrelationId = terminal.failureCorrelationId
                assertTrue(settledCorrelationId != null, "expected the failed turn to carry a correlationId; snapshots=${assistantSnapshots()}")
                assertTrue(
                    logging.errorCalls.any { it.second == "Unknown chat turn failure Reference: $settledCorrelationId" },
                    "expected the service log to carry the settled correlationId; errors=${logging.errorCalls}",
                )
            }
        }

    @Test
    @DisplayName("ENC-1274: unknown EXTRA_MODEL_TYPE falls back to DEFAULT without crashing")
    fun unknownModelTypeExtraFallsBackToDefault() =
        runTest(testDispatcher) {
            service.onStartCommand(startIntent(modelTypeName = "UNKNOWN_SLOT"), 0, 1)
            advanceUntilIdle()

            assertTrue(
                ModelType.DEFAULT in activeModelProvider.requestedModelTypes,
                "expected fallback to DEFAULT; requested=${activeModelProvider.requestedModelTypes}",
            )
            assertEquals(1, assistantSnapshots().count { it.isComplete })
        }

    @Test
    @DisplayName("ENC-1274: valid EXTRA_MODEL_TYPE decodes exactly")
    fun validModelTypeExtraDecodesExactly() =
        runTest(testDispatcher) {
            service.onStartCommand(startIntent(modelTypeName = ModelType.MAIN.name), 0, 1)
            advanceUntilIdle()

            assertTrue(
                ModelType.MAIN in activeModelProvider.requestedModelTypes,
                "expected MAIN; requested=${activeModelProvider.requestedModelTypes}",
            )
            assertEquals(1, assistantSnapshots().count { it.isComplete })
        }
}
