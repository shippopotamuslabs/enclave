package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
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
import kotlinx.coroutines.CancellationException
import java.util.UUID

internal sealed interface ApiAssignmentResolution {
    /**
     * Vault-backed credential (ENC-1159): no device key exists; chat goes
     * through the BYOK proxy with [vaultCredentialId] instead. Only for
     * OpenAI-compatible providers today (see `supportsByokVaultProxyChat`).
     * ENC-1165: this is the only cloud-chat resolution — device-key
     * (direct) resolution is gone.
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
    private val loggingPort: LoggingPort,
    private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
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

        // ENC-1159/ENC-1165 routing decision: cloud chat resolves only
        // through the BYOK proxy (vaulted rows). A device-key row is a
        // dedicated mismatch below — the client never calls a provider
        // API directly, so a key stored on device cannot drive chat.
        val vaulted =
            resolveVaultedAssignment(
                modelType = modelType,
                apiConfigId = apiConfigId,
                apiConfig = apiConfig,
                apiCreds = apiCreds,
            )
        if (vaulted != null) return vaulted

        if (apiConfig != null && apiCreds != null) {
            val detail =
                "modelType=$modelType apiConfigId=${apiConfigId.value} " +
                    "provider=${apiCreds.provider.name}"
            return ApiAssignmentResolution.Mismatch(
                errorType = OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                logMessage = "Assignment mismatch: device API key cannot drive cloud chat ($detail)",
                userMessage =
                    "${apiCreds.provider.displayName} credentials must be stored in your BYOK vault to use cloud chat. " +
                        "Re-add the credential in Settings with vault storage.",
            )
        }

        val detail =
            "modelType=$modelType apiConfigId=${apiConfigId.value} " +
                "configPresent=${apiConfig != null} credsPresent=${apiCreds != null} " +
                "provider=${apiCreds?.provider?.name ?: "none"}"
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
                        "No vault credential for $modelType (${apiCreds.provider.displayName}). " +
                            "Add the credential in Settings with vault storage.",
                )
        }
    }

    private fun resolveVaultedAssignment(
        modelType: ModelType,
        apiConfigId: ApiModelConfigurationId,
        apiConfig: ApiModelConfiguration?,
        apiCreds: ApiCredentials?,
    ): ApiAssignmentResolution? {
        if (apiConfig == null || apiCreds == null || !apiCreds.isByokVaulted) {
            return null
        }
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
                "${apiCreds.provider.displayName} credentials in the BYOK vault cannot be used for chat yet.",
        )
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
            emitOperationOutcomeUseCase(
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
