package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.core.testing.FakeStudioPort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1047: the Studio route forwards its navigation arguments to
 * [MultimodalViewModel.onStudioRouteArguments]; the ViewModel owns
 * the edit / animate / idle-clear decision and the first-entry guard
 * that used to live in the Route's `rememberSaveable` state.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StudioRouteArgumentsTest {
    private val studioRepository = FakeStudioPort()
    private lateinit var viewModel: MultimodalViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = MultimodalViewModelTestSupport.createViewModel(studioRepository = studioRepository)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `plain arguments clear an idle session on first entry only`() =
        runTest {
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.uiState.collect {}
                }

            viewModel.onPromptChange("leftover draft")
            advanceUntilIdle()
            assertEquals("leftover draft", viewModel.uiState.value.prompt)

            viewModel.onStudioRouteArguments(StudioRouteArguments())
            advanceUntilIdle()
            assertEquals("", viewModel.uiState.value.prompt)

            // A later plain argument change does not clear again.
            viewModel.onPromptChange("new draft")
            advanceUntilIdle()
            viewModel.onStudioRouteArguments(StudioRouteArguments())
            advanceUntilIdle()
            assertEquals("new draft", viewModel.uiState.value.prompt)
            job.cancel()
        }

    @Test
    fun `animate arguments forward to the animate flow`() =
        runTest {
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.uiState.collect {}
                }
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = "asset-1",
                        localUri = "file://image.jpg",
                        prompt = "Original Prompt",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                ),
            )

            viewModel.onStudioRouteArguments(StudioRouteArguments(animateAssetId = "asset-1"))
            advanceUntilIdle()

            assertEquals(StudioMediaTypeUi.VIDEO, viewModel.uiState.value.mediaType)
            job.cancel()
        }

    @Test
    fun `edit arguments take precedence over animate arguments`() =
        runTest {
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.uiState.collect {}
                }
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = "asset-1",
                        localUri = "file://image.jpg",
                        prompt = "Original Prompt",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                ),
            )

            viewModel.onStudioRouteArguments(
                StudioRouteArguments(editAssetId = "asset-1", animateAssetId = "asset-1"),
            )
            advanceUntilIdle()

            // The edit branch loads the asset as the reference image;
            // the animate branch would have switched the media type.
            assertEquals(StudioMediaTypeUi.IMAGE, viewModel.uiState.value.mediaType)
            job.cancel()
        }
}
