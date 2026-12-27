package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.observePendingSteer
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-1260: state-based ViewModel tests for the pending-steer chip actions in
 * `ChatViewModelSteer.kt` ([editPendingSteer], [removePendingSteer],
 * [pendingSteerTextFlow]). Assertions read resulting UI/session state only.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelSteerTest {
    private val chatId = ChatId("chat")

    private data class SteerSetup(
        val harness: ChatViewModelTestSupport.Harness,
        val session: TurnSession,
    ) {
        val viewModel: ChatViewModel get() = harness.viewModel
    }

    /**
     * Builds a harness whose orchestrator resolves steers through a real
     * [TurnSessionRegistry]. When [withPendingSteer] is set, the registered
     * session holds [VERBATIM] as its pending steer. When [adoptChat] is set,
     * [chatId] becomes the orchestrator's current chat.
     */
    private suspend fun steerSetup(
        withPendingSteer: Boolean,
        adoptChat: Boolean,
    ): SteerSetup {
        val registry = TurnSessionRegistry()
        val factory =
            TurnSessionFactory(
                chatPort = FakeChatPort(),
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = SystemClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = FakeMessagePort(),
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        factory.steerPort = FakeTurnSteerPort()
        val session =
            factory.start(
                mode = Mode.DEFAULT,
                key = ActiveChatTurnKey(chatId, MessageId("assistant")),
                userMessageId = MessageId("user"),
                primaryModelType = ModelType.DEFAULT,
            )
        registry.register(session)
        session.start()
        if (withPendingSteer) {
            session.submitSteer(VERBATIM)
        }
        val harness =
            ChatViewModelTestSupport.createHarness(
                settingsUseCases = FakeChatSettingsUseCases(),
                chatUseCases = FakeChatUseCases(),
                savedStateHandle = SavedStateHandle(),
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                inferenceLockManager = FakeInferenceLockManager(),
                modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase(),
                activeModelProvider = FakeActiveModelProvider(),
                toolExecutionEventPort = FakeToolExecutionEventPort(),
                errorHandler = FakeViewModelErrorHandler(),
                loggingPort = FakeLoggingPort(),
                activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
                playbackController = FakeTtsPlaybackController(),
                studioRepository = FakeStudioPort(),
                shareChatUseCase = FakeShareChatUseCase(),
                chatRepository = FakeChatPort(),
                exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
                stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
                steerComposer = SteerComposerUseCase(registry),
            )
        if (adoptChat) {
            harness.inferenceOrchestrator.adoptChatId(chatId)
        }
        return SteerSetup(harness = harness, session = session)
    }

    @Test
    fun `editPendingSteer retracts the pending steer and restores its verbatim into the input`() =
        runTest {
            val setup = steerSetup(withPendingSteer = true, adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertEquals(VERBATIM, setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.editPendingSteer()
            advanceUntilIdle()

            assertEquals(VERBATIM, setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
            assertNull(setup.session.observePendingSteer().value)
        }

    @Test
    fun `removePendingSteer retracts the pending steer without restoring it into the input`() =
        runTest {
            val setup = steerSetup(withPendingSteer = true, adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertEquals(VERBATIM, setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.removePendingSteer()
            advanceUntilIdle()

            assertEquals("draft", setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
            assertNull(setup.session.observePendingSteer().value)
        }

    @Test
    fun `editPendingSteer with no current chat is a no-op`() =
        runTest {
            val setup = steerSetup(withPendingSteer = true, adoptChat = false)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertNull(setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.editPendingSteer()
            advanceUntilIdle()

            assertEquals("draft", setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
            assertEquals(VERBATIM, setup.session.observePendingSteer().value)
        }

    @Test
    fun `removePendingSteer with no current chat is a no-op`() =
        runTest {
            val setup = steerSetup(withPendingSteer = true, adoptChat = false)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertNull(setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.removePendingSteer()
            advanceUntilIdle()

            assertEquals("draft", setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
            assertEquals(VERBATIM, setup.session.observePendingSteer().value)
        }

    @Test
    fun `editPendingSteer with no pending steer is a no-op`() =
        runTest {
            val setup = steerSetup(withPendingSteer = false, adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertNull(setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.editPendingSteer()
            advanceUntilIdle()

            assertEquals("draft", setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
        }

    @Test
    fun `removePendingSteer with no pending steer is a no-op`() =
        runTest {
            val setup = steerSetup(withPendingSteer = false, adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.onInputChange("draft")
            advanceUntilIdle()
            assertNull(setup.viewModel.uiState.value.pendingSteerText)

            setup.viewModel.removePendingSteer()
            advanceUntilIdle()

            assertEquals("draft", setup.viewModel.uiState.value.inputText)
            assertNull(setup.viewModel.uiState.value.pendingSteerText)
        }

    @Test
    fun `pendingSteerTextFlow emits null with no current chat`() =
        runTest {
            val setup = steerSetup(withPendingSteer = true, adoptChat = false)

            setup.viewModel.pendingSteerTextFlow().test {
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    private companion object {
        const val VERBATIM = "steer verbatim text"
    }
}
