package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.config.isByokVaulted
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

        // ENC-1159 routing decision, checked BEFORE the device-key path:
        // a vaulted row (metadata-only, no device key) never resolves a
        // keystore key — that lookup is a guaranteed miss — and routes
        // through the BYOK proxy when the provider supports proxy chat.
        // Alias-plus-local-key rows are not vaulted (see the domain
        // predicate) and keep the direct device-key path below.
        if (apiConfig != null && apiCreds != null && apiCreds.isByokVaulted) {
            val vaultCredentialId =
                requireNotNull(apiCreds.byokVaultCredentialId) {
                    "Vaulted credential must carry a vault credential id"
                }
            if (apiCreds.isByokVaultProxyEligible) {
                return ApiAssignmentResolution.Vaulted(
                    apiConfig = apiConfig,
                    apiCreds = apiCreds,
                    vaultCredentialId = vaultCredentialId,
                )
            }
            // Vaulted but the provider cannot be driven through the
            // proxy yet (Anthropic/Google native formats, fal media):
            // a dedicated mismatch, not the generic missing-key one.
            val detail =
                "modelType=$modelType apiConfigId=${apiConfigId.value} " +
                    "provider=${apiCreds.provider.name}"
            return ApiAssignmentResolution.Mismatch(
                errorType = OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                logMessage = "Assignment mismatch: BYOK vault provider unsupported ($detail)",
                userMessage =
                    "${apiCreds.provider.displayName} credentials in the BYOK vault cannot be used for chat yet. " +
                        "Use a device API key for this provider in Settings.",
            )
        }

        val apiKey = apiCreds?.let { apiKeyProvider.getApiKey(it.credentialAlias) }

        if (apiConfig != null && apiCreds != null && apiKey != null) {
            return ApiAssignmentResolution.Resolved(
                apiConfig = apiConfig,
                apiCreds = apiCreds,
                apiKey = apiKey,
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
