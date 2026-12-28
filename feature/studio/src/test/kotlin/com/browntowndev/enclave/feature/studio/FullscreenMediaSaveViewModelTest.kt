package com.browntowndev.enclave.feature.studio

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeMediaSaverPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.application.usecase.media.SaveMediaToGalleryUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FullscreenMediaSaveViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val mediaSaverPort = FakeMediaSaverPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: FullscreenMediaSaveViewModel

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        viewModel = FullscreenMediaSaveViewModel(SaveMediaToGalleryUseCase(mediaSaverPort), errorHandler)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun saveToGallery_emitsSuccessMessageWhenSaveSucceeds() =
        runTest {
            viewModel.saveFeedback.test {
                viewModel.saveToGallery(sampleAsset())
                assertEquals(FullscreenMediaSaveViewModel.SAVE_SUCCESS_MESSAGE, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun saveToGallery_emitsFailureMessageWhenSaveFails() =
        runTest {
            mediaSaverPort.saveResult = Result.failure(IllegalStateException("missing"))

            viewModel.saveFeedback.test {
                viewModel.saveToGallery(sampleAsset())
                assertEquals(FullscreenMediaSaveViewModel.SAVE_FAILURE_MESSAGE, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf("studio.media.save"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf(FullscreenMediaSaveViewModel.SAVE_FAILURE_MESSAGE), errorHandler.handledUserMessages)
            assertEquals(listOf("studio_media_save_failed"), errorHandler.handledMessages)
            assertEquals(listOf(OperationErrorType.HTTP_5XX), errorHandler.handledRequests.map { it.errorType })
        }

    @Test
    fun saveToGallery_passesEffectiveLocalUriForPersistedFile() =
        runTest {
            val file = File.createTempFile("studio", ".jpg")
            file.writeBytes(byteArrayOf(1, 2, 3))
            val persistedUri = "file://${file.absolutePath}"

            viewModel.saveToGallery(
                StudioMediaUi(
                    id = "perm-1",
                    localUri = persistedUri,
                    prompt = "Prompt",
                    mediaType = AlbumMediaTypeUi.IMAGE,
                    createdAt = 1L,
                ),
            )

            assertEquals(listOf(persistedUri to MediaCapability.IMAGE), mediaSaverPort.saveCalls)
            file.delete()
        }

    @Test
    fun saveToGallery_doesNotEmitFeedbackWhenSaveNotInvoked() =
        runTest {
            viewModel.saveFeedback.test {
                expectNoEvents()
            }
        }

    private fun sampleAsset(): StudioMediaUi =
        StudioMediaUi(
            id = "asset-1",
            localUri = "file:///data/user/0/com.app/files/studio.jpg",
            prompt = "Prompt",
            mediaType = AlbumMediaTypeUi.IMAGE,
            createdAt = 1L,
        )
}
