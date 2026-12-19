package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-892 characterization pins for the internal Chat state flows
 * (navigation chat id, active chat id, settings) that feed
 * [ChatViewModel.uiState], written before replacing
 * `SharingStarted.Eagerly` with `SharingStarted.WhileSubscribed(5_000)`
 * in `ChatViewModel`.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class ChatEagerSharingCharacterizationTest {
    private fun createViewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()): ChatViewModel =
        ChatViewModelTestSupport.createViewModel(
            settingsUseCases = FakeChatSettingsUseCases(),
            chatUseCases = FakeChatUseCases(),
            savedStateHandle = savedStateHandle,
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
        )

    @Test
    fun `uiState initial value is the default state before collection`() =
        runTest {
            val viewModel = createViewModel()

            assertEquals(ChatUiState(), viewModel.uiState.value)
        }

    @Test
    fun `uiState settles to a non-generating empty state while collected`() =
        runTest {
            val viewModel = createViewModel()
            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isGenerating)
            assertTrue(viewModel.uiState.value.messages.isEmpty())
            collector.cancel()
        }

    @Test
    fun `uiState for a navigation chat id settles while collected`() =
        runTest {
            val viewModel =
                createViewModel(SavedStateHandle(mapOf(ChatNavArgs.CHAT_ID to "chat-42")))
            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isGenerating)
            collector.cancel()
        }
}
