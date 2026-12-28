package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class OnboardingFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, onboardingFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, onboardingFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, onboardingFailureErrorType(ProvidedInferenceException.StreamEndedUnexpectedly()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            onboardingFailureErrorType(ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog")),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, onboardingFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, onboardingFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, onboardingFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, onboardingFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            onboardingFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, onboardingFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, onboardingFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, onboardingFailureErrorType(RuntimeException("x")))
    }

    @Test
    fun `direct wrapper routes every onboarding operation as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()
        val operations =
            listOf(
                "onboarding.model.discovery" to "onboarding_model_discovery_failed",
                "onboarding.media.discovery" to "onboarding_media_discovery_failed",
                "onboarding.media.detail" to "onboarding_media_detail_failed",
                "onboarding.tts.discovery" to "onboarding_tts_discovery_failed",
                "onboarding.signin.google" to "onboarding_signin_google_failed",
                "onboarding.continueWithoutAccount" to "onboarding_continue_without_account_failed",
                "onboarding.provider.assign" to "onboarding_provider_assign_failed",
                "onboarding.provided.seedDefault" to "onboarding_provided_seed_default_failed",
                "onboarding.tts.save" to "onboarding_tts_save_failed",
                "onboarding.tts.setDefault" to "onboarding_tts_set_default_failed",
                "onboarding.media.save" to "onboarding_media_save_failed",
                "onboarding.optionalSetup.skip" to "onboarding_optional_setup_skip_failed",
            )

        operations.forEach { (operationName, devMessage) ->
            handler.handleOnboardingFailure(
                operationName = operationName,
                userMessage = "",
                cause = IOException("No space left on device"),
                devMessage = devMessage,
            )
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
    fun `missing cause maps to the concrete fallback, never UNKNOWN`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleOnboardingFailure(
            operationName = "onboarding.provider.assign",
            userMessage = "Failed to save provider",
            cause = null,
            devMessage = "onboarding_provider_assign_failed",
        )

        val request = handler.handledRequests.single()
        assertEquals("onboarding.provider.assign", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
        assertEquals("onboarding_provider_assign_failed", request.devMessage)
    }

    @Test
    fun `cancellation emits nothing through the direct wrapper`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleOnboardingFailure(
            operationName = "onboarding.model.discovery",
            userMessage = "",
            cause = CancellationException("cancelled"),
            devMessage = "onboarding_model_discovery_failed",
        )

        assertTrue(handler.handledRequests.isEmpty())
    }
}
