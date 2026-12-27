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
import com.browntowndev.enclave.core.testing.download.FakeInFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.ui.component.download.InFeaturePackOfferKindUi
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatOptionalPackOfferTest {
    private fun createViewModel(optionalPackUseCases: FakeInFeatureOptionalPackUseCases): ChatViewModel =
        ChatViewModelTestSupport.createViewModel(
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
            optionalPackUseCases = optionalPackUseCases.bundle,
        )

    @Test
    fun `chat exposes optional pack offer and repair prompts and delegates actions`() =
        runTest {
            val packUseCases = FakeInFeatureOptionalPackUseCases()
            val offerPrompt =
                InFeatureOptionalPackPrompt(
                    packId = "asset:gemma-4.litertlm",
                    displayName = "Gemma 4 E4B",
                    totalBytes = 3_486_040_064L,
                    kind = InFeaturePackOfferKind.OFFER_DOWNLOAD,
                    affectedSlots = emptyList(),
                    fileSpecs = emptyList(),
                    localFileNamesToClean = listOf("gemma-4.litertlm"),
                )
            packUseCases.promptFlow.value = offerPrompt
            val viewModel = createViewModel(packUseCases)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals("asset:gemma-4.litertlm", viewModel.uiState.value.optionalPackPrompt?.packId)
            assertEquals(InFeaturePackOfferKindUi.OFFER_DOWNLOAD, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.onDownloadOptionalPack()
            viewModel.onDeclineOptionalPack()
            advanceUntilIdle()

            assertEquals(listOf(offerPrompt), packUseCases.startDownloadCalls)
            assertEquals(listOf("asset:gemma-4.litertlm"), packUseCases.declineCalls)

            val repairPrompt =
                offerPrompt.copy(
                    kind = InFeaturePackOfferKind.REPAIR_PACK,
                    affectedSlots = listOf(ModelType.DEFAULT, ModelType.MAIN),
                    errorMessage = "Missing model file",
                )
            packUseCases.promptFlow.value = repairPrompt
            advanceUntilIdle()

            assertEquals(InFeaturePackOfferKindUi.REPAIR_PACK, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.onRepairOptionalPack()
            viewModel.onUnassignBrokenOptionalPack()
            advanceUntilIdle()

            assertEquals(listOf(repairPrompt), packUseCases.repairCalls)
            assertEquals(listOf(repairPrompt), packUseCases.unassignCalls)
            collectJob.cancel()
        }
}
