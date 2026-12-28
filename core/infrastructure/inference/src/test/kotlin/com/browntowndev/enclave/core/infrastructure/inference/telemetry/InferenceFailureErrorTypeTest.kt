package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.net.SocketTimeoutException

class InferenceFailureErrorTypeTest {
    @Test
    fun `every failure kind pins its bounded error type`() {
        val expected =
            mapOf(
                ChatInferenceFailureKind.GENERIC to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.UNKNOWN to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.PROMPT_TOO_LARGE to OperationErrorType.VALIDATION_FAILED,
                ChatInferenceFailureKind.BUSY to OperationErrorType.RATE_LIMITED,
                ChatInferenceFailureKind.DECRYPT_FAILURE to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.UNAUTHENTICATED to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.ENTITLEMENT_REQUIRED to OperationErrorType.AUTH_NOT_ENTITLED,
                ChatInferenceFailureKind.KEY_NOT_PROVISIONED to OperationErrorType.AUTH_NOT_ENTITLED,
                ChatInferenceFailureKind.RATE_LIMITED to OperationErrorType.RATE_LIMITED,
                ChatInferenceFailureKind.AUTH_FAILURE to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.ACCESS_DENIED to OperationErrorType.AUTH_NOT_ENTITLED,
                ChatInferenceFailureKind.ENDPOINT_NOT_FOUND to OperationErrorType.RESOURCE_NOT_FOUND,
                ChatInferenceFailureKind.PROVIDER_UNAVAILABLE to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.NETWORK_OFFLINE to OperationErrorType.NETWORK_OFFLINE,
                ChatInferenceFailureKind.TRANSPORT_FAILURE to OperationErrorType.NETWORK_OFFLINE,
                ChatInferenceFailureKind.INTERRUPTED to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.INVALID_REQUEST to OperationErrorType.VALIDATION_FAILED,
                ChatInferenceFailureKind.AGENT_LIMIT to OperationErrorType.VALIDATION_FAILED,
                ChatInferenceFailureKind.TOKEN_LIMIT to OperationErrorType.VALIDATION_FAILED,
                ChatInferenceFailureKind.AGENT_INTERNAL to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.MODEL_STOPPED to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED to OperationErrorType.HTTP_4XX,
                ChatInferenceFailureKind.TOOL_BLOCKED to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND to OperationErrorType.RESOURCE_NOT_FOUND,
                ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND to OperationErrorType.RESOURCE_NOT_FOUND,
                ChatInferenceFailureKind.BYOK_KEY_UNREADABLE to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.BYOK_KEY_REJECTED to OperationErrorType.AUTH_UNAUTHENTICATED,
                ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR to OperationErrorType.HTTP_5XX,
                ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR to OperationErrorType.HTTP_5XX,
            )

        assertEquals(ChatInferenceFailureKind.entries.toSet(), expected.keys)
        expected.forEach { (kind, errorType) ->
            assertEquals(errorType, inferenceFailureErrorType(failureKind = kind, cause = null), kind.name)
        }
    }

    @Test
    fun `provided inference causes keep the discovery http mapping`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            inferenceFailureErrorType(null, ProvidedInferenceException.Unauthenticated()),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            inferenceFailureErrorType(null, ProvidedInferenceException.RateLimited()),
        )
        assertEquals(
            OperationErrorType.HTTP_4XX,
            inferenceFailureErrorType(null, ProvidedInferenceException.EntitlementRequired("entitlement_required")),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            inferenceFailureErrorType(null, ProvidedInferenceException.Upstream(status = 503, code = "upstream_error")),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            inferenceFailureErrorType(null, ProvidedInferenceException.StreamEndedUnexpectedly()),
        )
    }

    @Test
    fun `catalog causes keep the discovery code mapping`() {
        val expected =
            mapOf(
                ApiModelCatalogErrorCode.UNAUTHENTICATED to OperationErrorType.AUTH_UNAUTHENTICATED,
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL to OperationErrorType.AUTH_UNAUTHENTICATED,
                ApiModelCatalogErrorCode.NOT_ENTITLED to OperationErrorType.AUTH_NOT_ENTITLED,
                ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR to OperationErrorType.HTTP_4XX,
                ApiModelCatalogErrorCode.RATE_LIMITED to OperationErrorType.RATE_LIMITED,
                ApiModelCatalogErrorCode.NETWORK_ERROR to OperationErrorType.NETWORK_OFFLINE,
                ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR to OperationErrorType.HTTP_5XX,
                ApiModelCatalogErrorCode.UPSTREAM_ERROR to OperationErrorType.HTTP_5XX,
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE to OperationErrorType.HTTP_5XX,
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED to OperationErrorType.RESOURCE_NOT_FOUND,
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER to OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
            )

        assertEquals(ApiModelCatalogErrorCode.entries.toSet(), expected.keys)
        expected.forEach { (code, errorType) ->
            assertEquals(
                errorType,
                inferenceFailureErrorType(null, ApiModelCatalogException(errorCode = code, message = "catalog")),
                code.name,
            )
        }
    }

    @Test
    fun `agent failure cause unwraps its kind and local signals map directly`() {
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            inferenceFailureErrorType(
                failureKind = null,
                cause = AgentFailureException(kind = ChatInferenceFailureKind.RATE_LIMITED, message = "slow down"),
            ),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.UNKNOWN,
                cause = IllegalArgumentException("bad input"),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            inferenceFailureErrorType(null, SecurityException("denied")),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            inferenceFailureErrorType(null, FileNotFoundException("missing")),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            inferenceFailureErrorType(null, RuntimeException(SocketTimeoutException("timed out"))),
        )
    }

    @Test
    fun `provider cause wins over the failure kind`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                cause = ProvidedInferenceException.Unauthenticated(),
            ),
        )
    }

    @Test
    fun `wrapped provided cause wins over wrapper and event kinds`() {
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                cause =
                    AgentFailureException(
                        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                        message = "provider unavailable",
                        cause = ProvidedInferenceException.RateLimited(),
                    ),
            ),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                cause =
                    AgentFailureException(
                        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                        message = "provider unavailable",
                        cause =
                            ApiModelCatalogException(
                                errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                                message = "catalog",
                            ),
                    ),
            ),
        )
    }

    @Test
    fun `unknown event kind unwraps the wrapper kind before local signals`() {
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.UNKNOWN,
                cause = AgentFailureException(kind = ChatInferenceFailureKind.RATE_LIMITED, message = "slow down"),
            ),
        )
    }

    @Test
    fun `agent internal defers to cause local signals`() {
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            inferenceFailureErrorType(
                failureKind = ChatInferenceFailureKind.AGENT_INTERNAL,
                cause = IllegalArgumentException("bad input"),
            ),
        )
    }

    @Test
    fun `null kind and null cause fall back to the concrete bucket`() {
        assertEquals(OperationErrorType.HTTP_5XX, inferenceFailureErrorType(null, null))
        assertEquals(
            OperationErrorType.HTTP_5XX,
            inferenceFailureErrorType(null, IllegalStateException("boom")),
        )
    }
}
