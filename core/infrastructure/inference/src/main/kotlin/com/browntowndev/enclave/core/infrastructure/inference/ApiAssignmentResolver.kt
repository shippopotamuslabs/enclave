package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaulted
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import java.util.UUID
import kotlinx.coroutines.CancellationException

internal sealed interface ApiAssignmentResolution {
    data class Resolved(
        val apiConfig: ApiModelConfiguration,
        val apiCreds: ApiCredentials,
        val apiKey: String,
    ) : ApiAssignmentResolution

    /**
     * Vault-backed credential (ENC-1159): no device key exists; chat goes
     * through the BYOK proxy with [vaultCredentialId] instead. Only for
     * OpenAI-compatible providers today (see `supportsByokVaultProxyChat`).
     */
    data class Vaulted(
        val apiConfig: ApiModelConfiguration,
        val apiCreds: ApiCredentials,
        val vaultCredentialId: String,
    ) : ApiAssignmentResolution

    data class Mismatch(
        val errorType: OperationErrorType,
        val logMessage: String,
        val userMessage: String,
    ) : ApiAssignmentResolution
}

internal class ApiAssignmentResolver(
    private val apiModelRepository: ApiModelPort,
    private val apiKeyProvider: ApiKeyProviderPort,
    private val loggingPort: LoggingPort,
    private val telemetryEventPort: TelemetryEventPort,
) {
    companion object {
        private const val TAG = "InferenceFactory"
        private const val OPERATION_NAME = "inference.assignment_resolve"
    }

    suspend fun resolve(
        modelType: ModelType,
        apiConfigId: ApiModelConfigurationId,
    ): ApiAssignmentResolution {
        val apiConfig = apiModelRepository.getConfigurationById(apiConfigId)
        val apiCreds = apiConfig?.let { apiModelRepository.getCredentialsById(it.apiCredentialsId) }
        val apiKey = apiCreds?.let { apiKeyProvider.getApiKey(it.credentialAlias) }

        if (apiConfig != null && apiCreds != null && apiKey != null) {
            return ApiAssignmentResolution.Resolved(
                apiConfig = apiConfig,
                apiCreds = apiCreds,
                apiKey = apiKey,
            )
        }

        // ENC-1159 routing decision: a vaulted credential (metadata-only
        // row, no device key) routes through the BYOK proxy for
        // OpenAI-compatible providers. Native-format providers
        // (Anthropic/Google) fall through to the mismatch below until a
        // native-format proxy client lands.
        val vaultCredentialId = apiCreds?.byokVaultCredentialId
        val vaultedProxyEligible =
            apiConfig != null &&
                apiCreds?.encryptedApiKey == null &&
                apiCreds?.provider?.supportsByokVaultProxyChat == true &&
                apiKey == null &&
                vaultCredentialId != null
        if (vaultedProxyEligible) {
            return ApiAssignmentResolution.Vaulted(
                apiConfig = apiConfig,
                apiCreds = apiCreds,
                vaultCredentialId = vaultCredentialId,
            )
        }

        val detail =
            "modelType=$modelType apiConfigId=${apiConfigId.value} " +
                "configPresent=${apiConfig != null} credsPresent=${apiCreds != null} " +
                "provider=${apiCreds?.provider?.name ?: "none"} keyPresent=${apiKey != null}"
        return when {
            apiConfig == null ->
                ApiAssignmentResolution.Mismatch(
                    errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                    logMessage = "Assignment mismatch: API configuration missing ($detail)",
                    userMessage = "Assigned API model configuration for $modelType could not be found.",
                )
            apiCreds == null ->
                ApiAssignmentResolution.Mismatch(
                    errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                    logMessage = "Assignment mismatch: API credentials missing ($detail)",
                    userMessage = "Assigned API credentials for $modelType could not be found.",
                )
            else ->
                ApiAssignmentResolution.Mismatch(
                    errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
                    logMessage = "Assignment mismatch: API key missing ($detail)",
                    userMessage =
                        "API key is missing for $modelType (${apiCreds.provider.displayName}). " +
                            "Re-enter your API key in Settings.",
                )
        }
    }

    suspend fun reportMismatch(
        mismatch: ApiAssignmentResolution.Mismatch,
        isTerminalFailure: Boolean,
    ) {
        if (!isTerminalFailure) {
            loggingPort.warning(
                TAG,
                "${mismatch.logMessage}; falling back to assigned local configuration",
            )
            return
        }

        loggingPort.error(TAG, mismatch.logMessage)
        try {
            telemetryEventPort.emitOperationOutcome(
                OperationOutcome(
                    eventId = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    operationName = OPERATION_NAME,
                    outcome = OperationOutcomeKind.FAILURE,
                    failureClass = FailureClassification.EXCEPTIONAL,
                    errorType = mismatch.errorType,
                    errorMessage = mismatch.logMessage,
                    isTerminal = true,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (ignored: Exception) {
            // Telemetry persistence failure must never mask the primary configuration error.
        }
    }
}
