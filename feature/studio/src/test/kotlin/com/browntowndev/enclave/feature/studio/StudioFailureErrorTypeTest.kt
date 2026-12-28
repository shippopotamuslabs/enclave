package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.EmptyCoroutineContext

class StudioFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, studioFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, studioFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(OperationErrorType.HTTP_5XX, studioFailureErrorType(ProvidedInferenceException.Upstream(503, "upstream")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, studioFailureErrorType(ProvidedInferenceException.StreamEndedUnexpectedly()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            studioFailureErrorType(ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog")),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            discoveryFailureErrorType(ProvidedInferenceException.Unauthenticated()),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, studioFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, studioFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, studioFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, studioFailureErrorType(SecurityException("denied")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, studioFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            studioFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, studioFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, studioFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, studioFailureErrorType(RuntimeException("x")))
    }

    @Test
    fun `direct wrapper routes generation begin failure as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()
        val cause = IllegalStateException("dispatch boom")

        handler.handleStudioFailure(
            operationName = "studio.generation.begin",
            userMessage = "Failed to start generation. Please try again.",
            cause = cause,
            devMessage = "studio_generation_begin_failed",
        )

        val request = handler.handledRequests.single()
        assertEquals("studio.generation.begin", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
        assertEquals("studio_generation_begin_failed", request.devMessage)
        assertSame(cause, request.cause)
    }

    @Test
    fun `direct wrapper routes media save failure as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleStudioFailure(
            operationName = "studio.media.save",
            userMessage = FullscreenMediaSaveViewModel.SAVE_FAILURE_MESSAGE,
            cause = FileNotFoundException("missing"),
            devMessage = "studio_media_save_failed",
        )

        val request = handler.handledRequests.single()
        assertEquals("studio.media.save", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, request.errorType)
        assertEquals("studio_media_save_failed", request.devMessage)
    }

    @Test
    fun `direct wrapper routes every gallery operation as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()
        val operations =
            listOf(
                "studio.gallery.album.create" to "studio_gallery_album_create_failed",
                "studio.gallery.album.rename" to "studio_gallery_album_rename_failed",
                "studio.gallery.media.delete" to "studio_gallery_media_delete_failed",
                "studio.gallery.album.delete" to "studio_gallery_album_delete_failed",
                "studio.gallery.media.share" to "studio_gallery_media_share_failed",
                "studio.gallery.media.shareSingle" to "studio_gallery_media_share_single_failed",
                "studio.gallery.media.move" to "studio_gallery_media_move_failed",
            )

        operations.forEach { (operationName, devMessage) ->
            handler.handleStudioFailure(operationName, "", IOException("No space left on device"), devMessage)
        }

        assertEquals(operations.map { it.first }, handler.handledOperationNames)
        assertEquals(List(operations.size) { FailureClassification.EXPECTED }, handler.handledClassifications)
        assertEquals(
            List(operations.size) { OperationErrorType.INSUFFICIENT_STORAGE },
            handler.handledRequests.map { it.errorType },
        )
        assertEquals(operations.map { it.second }, handler.handledRequests.map { it.devMessage })
    }

    @Test
    fun `direct wrapper routes speech transcription failure as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleStudioFailure(
            operationName = "studio.speech.transcription",
            userMessage = "Speech transcription failed.",
            cause = SocketTimeoutException("slow"),
            devMessage = "studio_speech_transcription_failed",
        )

        val request = handler.handledRequests.single()
        assertEquals("studio.speech.transcription", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, request.errorType)
        assertEquals("studio_speech_transcription_failed", request.devMessage)
    }

    @Test
    fun `launch handler binds the studio mapping`() {
        val handler = FakeViewModelErrorHandler()
        val exceptionHandler =
            handler.studioCoroutineExceptionHandler(
                operationName = "studio.media.save",
                devMessage = "studio_media_save_failed",
                userMessage = FullscreenMediaSaveViewModel.SAVE_FAILURE_MESSAGE,
            )

        exceptionHandler.handleException(EmptyCoroutineContext, UnknownHostException("dns"))

        val request = handler.handledRequests.single()
        assertEquals("studio.media.save", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.NETWORK_OFFLINE, request.errorType)
        assertEquals("studio_media_save_failed", request.devMessage)
    }

    @Test
    fun `cancellation emits nothing through the direct wrapper`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleStudioFailure(
            operationName = "studio.generation.begin",
            userMessage = "Failed to start generation. Please try again.",
            cause = CancellationException("cancelled"),
            devMessage = "studio_generation_begin_failed",
        )

        assertTrue(handler.handledRequests.isEmpty())
    }
}
