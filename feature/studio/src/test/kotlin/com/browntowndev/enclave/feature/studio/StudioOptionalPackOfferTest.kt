package com.browntowndev.enclave.feature.studio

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
class StudioOptionalPackOfferTest {
    private fun createViewModel(optionalPackUseCases: FakeInFeatureOptionalPackUseCases): MultimodalViewModel =
        MultimodalViewModelTestSupport.createViewModel(
            optionalPackUseCases = optionalPackUseCases.bundle,
        )

    @Test
    fun `studio exposes optional pack offer and delegates actions without leaving screen`() =
        runTest {
            val packUseCases = FakeInFeatureOptionalPackUseCases()
            val offerPrompt =
                InFeatureOptionalPackPrompt(
                    packId = "sdxl",
                    displayName = "RealVis XL v5",
                    totalBytes = 3_504_486_107L,
                    kind = InFeaturePackOfferKind.OFFER_DOWNLOAD,
                    affectedSlots = emptyList(),
                    fileSpecs = emptyList(),
                    localFileNamesToClean = listOf("realvis.zip"),
                )
            packUseCases.promptFlow.value = offerPrompt
            val viewModel = createViewModel(packUseCases)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals("sdxl", viewModel.uiState.value.optionalPackPrompt?.packId)
            assertEquals(InFeaturePackOfferKindUi.OFFER_DOWNLOAD, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.optionalPackActions.onDownload()
            viewModel.optionalPackActions.onDecline()
            advanceUntilIdle()

            assertEquals(listOf(offerPrompt), packUseCases.startDownloadCalls)
            assertEquals(listOf("sdxl"), packUseCases.declineCalls)

            val repairPrompt =
                offerPrompt.copy(
                    kind = InFeaturePackOfferKind.REPAIR_PACK,
                    affectedSlots = listOf(ModelType.IMAGE_GENERATION),
                    errorMessage = "Hash mismatch",
                )
            packUseCases.promptFlow.value = repairPrompt
            advanceUntilIdle()

            assertEquals(InFeaturePackOfferKindUi.REPAIR_PACK, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.optionalPackActions.onRepair()
            viewModel.optionalPackActions.onUnassign()
            advanceUntilIdle()

            assertEquals(listOf(repairPrompt), packUseCases.repairCalls)
            assertEquals(listOf(repairPrompt), packUseCases.unassignCalls)
            collectJob.cancel()
        }
}
