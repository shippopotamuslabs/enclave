package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import com.browntowndev.enclave.application.usecase.chat.ChatCapablePresets
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelCouncilSeatTest {
    private val settingsUseCases = FakeChatSettingsUseCases()
    private val chatUseCases = FakeChatUseCases()
    private val setDefaultModel = FakeSetDefaultModelUseCase()
    private lateinit var viewModel: ChatViewModel
    private lateinit var harness: ChatViewModelTestSupport.Harness

    private fun providedModel(modelId: String, displayName: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = displayName,
            isMultimodal = false,
            contextLength = 8192,
            promptUsdPerMillion = 0.0,
            completionUsdPerMillion = 0.0,
            supportsReasoning = false,
        )

    @BeforeEach
    fun setUp() {
        chatUseCases.getChatCapablePresetsUseCase.flow =
            flowOf(
                ChatCapablePresets(
                    localAssets = emptyList(),
                    apiAssets = emptyList(),
                    providedAssets = listOf(providedModel("cloud-keep", "Cloud Keep")),
                ),
            )
        harness = createHarnessFor(chatUseCases)
        viewModel = harness.viewModel
    }

    private fun createHarnessFor(useCases: FakeChatUseCases): ChatViewModelTestSupport.Harness =
        ChatViewModelTestSupport.createHarness(
            settingsUseCases = settingsUseCases,
            chatUseCases = useCases,
            savedStateHandle = SavedStateHandle(),
            cancelInferenceUseCase = FakeCancelInferenceUseCase(),
            inferenceLockManager = FakeInferenceLockManager(),
            modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase(),
            activeModelProvider = FakeActiveModelProvider(),
            toolExecutionEventPort = FakeToolExecutionEventPort(),
            errorHandler = FakeViewModelErrorHandler(),
            activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
            playbackController = FakeTtsPlaybackController(),
            studioRepository = FakeStudioPort(),
            shareChatUseCase = FakeShareChatUseCase(),
            chatRepository = FakeChatPort(),
            exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
            stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
            setDefaultModelUseCase = setDefaultModel,
        )

    /**
     * ViewModel wired to the real [com.browntowndev.enclave.application.usecase.chat.GetChatCapablePresetsUseCase]
     * filtering over port fakes: both provided models are in the roster and
     * default-enabled, but the seeded allowlist enables only `cloud-keep`, so
     * real filtering must drop `cloud-drop`.
     */
    private fun createRealPresetsViewModel(): ChatViewModel {
        val realPresets =
            FakeGetChatCapablePresetsUseCase(
                authManager =
                    FakeAuthManager(
                        AuthState.Authenticated(
                            UserProfile(uid = "uid-1", displayName = "User", email = null, photoUrl = null),
                        ),
                    ),
                enabledModelsPort =
                    FakeEnabledModelsPort(
                        EnabledModelsState(enabledModelIds = setOf("cloud-keep"), isSeeded = true),
                    ),
                providedCatalogPort =
                    FakeProvidedCatalogPort(
                        initialRoster =
                            listOf(
                                providedModel("cloud-keep", "Cloud Keep"),
                                providedModel("cloud-drop", "Cloud Drop"),
                            ),
                        initialDefaultEnabledModelIds = setOf("cloud-keep", "cloud-drop"),
                    ),
            ).apply { useRealImplementation = true }
        val realChatUseCases = FakeChatUseCases(getChatCapablePresetsUseCase = realPresets)
        return createHarnessFor(realChatUseCases).viewModel
    }

    @Test
    fun `tap seat opens picker scoped to that seat slot`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()

            val picker = viewModel.uiState.value.councilSeatPicker
            assertEquals(PipelineStepUi.DRAFT_ONE, picker?.seat)
            assertEquals("Draft One", picker?.slotLabel)
        }

    @Test
    fun `seat picker shows only enabled preset assets`() =
        runTest {
            // Real GetChatCapablePresetsUseCase filtering (ENC-623 R1): the
            // roster carries cloud-keep and cloud-drop, the seeded allowlist
            // enables only cloud-keep, so the picker must drop cloud-drop.
            val realViewModel = createRealPresetsViewModel()
            collectChatUiState(realViewModel)
            realViewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.SYNTHESIS)
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf("cloud-keep"),
                realViewModel.uiState.value.modelOverrideSheetProvidedAssets.map { it.modelId },
            )
            assertTrue(realViewModel.uiState.value.modelOverrideSheetLocalAssets.isEmpty())
        }

    @Test
    fun `pick updates seat map and shows make-default prompt`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_TWO)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            assertEquals(
                ChatModelOverride.Provided(
                    ProvidedModelConfigurationId("cloud-keep"),
                    "Cloud Keep",
                ),
                harness.chatInputCoordinator.councilSeatOverrides.value[PipelineStepUi.DRAFT_TWO],
            )
            assertNull(viewModel.uiState.value.councilSeatPicker)
            assertEquals(
                "Cloud Keep",
                viewModel.uiState.value.pendingSeatDefaultPrompt?.modelDisplayName,
            )
            assertEquals(
                "Draft Two",
                viewModel.uiState.value.pendingSeatDefaultPrompt?.seatLabel,
            )
            assertEquals(
                mapOf(ModelType.DRAFT_TWO to "Cloud Keep"),
                viewModel.chatInputCoordinator.councilSeatOverridesBySlot()
                    .mapValues { (_, override) -> override.displayName },
            )
        }

    @Test
    fun `make-default Yes calls SetDefault with seat slot and picked target`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.FINAL)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            viewModel.chatModelAssignment.onConfirmSeatDefault()
            runCurrent()
            advanceUntilIdle()

            assertEquals(
                listOf(
                    FakeSetDefaultModelUseCase.Args(
                        modelType = ModelType.FINAL_SYNTHESIS,
                        target = DefaultModelTarget.Provided("cloud-keep"),
                    ),
                ),
                setDefaultModel.calls,
            )
            assertNull(viewModel.uiState.value.pendingSeatDefaultPrompt)
        }

    @Test
    fun `make-default No keeps seat map only`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            viewModel.chatModelAssignment.onDismissSeatDefault()
            runCurrent()

            assertTrue(setDefaultModel.calls.isEmpty())
            assertNull(viewModel.uiState.value.pendingSeatDefaultPrompt)
            assertEquals(
                "Cloud Keep",
                harness.chatInputCoordinator.councilSeatOverrides.value[PipelineStepUi.DRAFT_ONE]
                    ?.displayName,
            )
        }

    @Test
    fun `new chat clears seat overrides`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            viewModel.chatModelAssignment.onDismissSeatDefault()

            viewModel.chatGenerationActions.createNewChat()
            runCurrent()

            assertTrue(harness.chatInputCoordinator.councilSeatOverrides.value.isEmpty())
        }

    @Test
    fun `navigate to different chat clears seat overrides and pending prompt`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-a"))
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            assertTrue(harness.chatInputCoordinator.councilSeatOverrides.value.isNotEmpty())

            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-b"))
            runCurrent()

            assertTrue(harness.chatInputCoordinator.councilSeatOverrides.value.isEmpty())
            assertNull(viewModel.uiState.value.pendingSeatDefaultPrompt)
            assertNull(viewModel.uiState.value.councilSeatPicker)
        }

    @Test
    fun `navigate to same chat keeps seat overrides`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-a"))
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()

            viewModel.chatGenerationActions.onNavigationChatIdChanged(ChatId("chat-a"))
            runCurrent()

            assertEquals(
                "Cloud Keep",
                harness.chatInputCoordinator.councilSeatOverrides.value[PipelineStepUi.DRAFT_ONE]
                    ?.displayName,
            )
        }

    @Test
    fun `leaving council mode clears seat overrides`() =
        runTest {
            collectChatUiState(viewModel)
            viewModel.chatInputActions.onModeChange(ChatModeUi.COUNCIL)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatClick(PipelineStepUi.DRAFT_ONE)
            runCurrent()
            viewModel.chatModelAssignment.onCouncilSeatSelected(AssignmentSelection.Provided("cloud-keep"))
            runCurrent()
            assertTrue(harness.chatInputCoordinator.councilSeatOverrides.value.isNotEmpty())

            viewModel.chatInputActions.onModeChange(ChatModeUi.DEFAULT)
            runCurrent()

            assertTrue(harness.chatInputCoordinator.councilSeatOverrides.value.isEmpty())
            assertNull(viewModel.uiState.value.pendingSeatDefaultPrompt)
        }

}
