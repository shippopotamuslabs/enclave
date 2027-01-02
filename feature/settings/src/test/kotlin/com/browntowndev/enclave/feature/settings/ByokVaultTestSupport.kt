package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.UpdateByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokVaultPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals

/** Recorded snackbar and success flag for one save call; filled as coroutines advance. */
internal class RecordedVaultSave {
    var snackbar: String? = null
    var succeeded: Boolean = false
}

/**
 * Shared coordinator/draft factories for the vault settings tests
 * (ENC-1159), split across [ByokVaultSettingsTest] and
 * [ByokVaultOutcomeTelemetryTest].
 */
internal interface ByokVaultTestSupport {
    fun saveApiCredentials(
        coordinator: ByokProvidersCoordinator,
        scope: CoroutineScope,
        apiState: MutableStateFlow<ApiProvidersTransientState>,
        apiKey: String = "sk-secret",
        isSignedIn: Boolean,
    ): RecordedVaultSave {
        val result = RecordedVaultSave()
        coordinator.onSaveApiCredentials(
            scope = scope,
            apiState = apiState,
            currentApiKey = MutableStateFlow(apiKey),
            callbacks =
                VaultSaveCallbacks(
                    onSuccess = { _, _ -> result.succeeded = true },
                    onShowSnackbar = { result.snackbar = it },
                ),
            isSignedIn = isSignedIn,
        )
        return result
    }

    fun coordinator(
        apiProviderUseCases: FakeSettingsApiProviderUseCases,
        vaultPort: FakeByokVaultPort,
        repository: FakeApiModelPort,
        deletionUseCases: FakeSettingsDeletionUseCases = FakeSettingsDeletionUseCases(),
        deletionHelper: SettingsDeletionHelper? = null,
        telemetry: FakeTelemetry = FakeTelemetry(),
        keyProvider: FakeApiKeyProvider = FakeApiKeyProvider(),
    ): ByokProvidersCoordinator =
        ByokProvidersCoordinator(
            apiProviderUseCases = apiProviderUseCases,
            deletionHelper =
                deletionHelper
                    ?: SettingsDeletionHelper(deletionUseCases, ReassignmentOptionUiMapper(), FakeViewModelErrorHandler()),
            apiModelAssetUiMapper = ApiModelAssetUiMapper(),
            errorHandler = FakeViewModelErrorHandler(),
            operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock()),
            clock = SystemClock(),
            saveByokCredentialUseCase =
                SaveByokCredentialUseCaseImpl(
                    enrollByokVaultCredentialUseCase = EnrollByokVaultCredentialUseCaseImpl(vaultPort, repository, keyProvider),
                    saveApiCredentialsUseCase = SaveApiCredentialsUseCaseImpl(repository),
                    apiModelRepository = repository,
                    updateByokVaultCredentialUseCase = UpdateByokVaultCredentialUseCaseImpl(vaultPort, repository),
                ),
            deleteByokVaultCredentialUseCase = DeleteByokVaultCredentialUseCaseImpl(vaultPort),
        )

    fun vaultCoordinator(
        apiProviderUseCases: FakeSettingsApiProviderUseCases,
        deleteUseCase: FakeDeleteByokVaultCredentialUseCase,
        telemetry: FakeTelemetry,
    ): ByokVaultProvidersCoordinator =
        ByokVaultProvidersCoordinator(
            apiProviderUseCases = apiProviderUseCases,
            apiModelAssetUiMapper = ApiModelAssetUiMapper(),
            saveByokCredentialUseCase = FakeSaveByokCredentialUseCase(),
            deleteByokVaultCredentialUseCase = deleteUseCase,
            outcomeEmitter =
                ByokVaultOutcomeEmitter(
                    operationOutcomeEmitter = OperationOutcomeEmitter(telemetry = telemetry, clock = SystemClock()),
                ),
        )

    fun assertVaultFailureOutcome(
        outcome: OperationOutcome,
        operationName: String,
        errorType: OperationErrorType,
    ) {
        assertEquals(operationName, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
        assertEquals(errorType.failureClass, outcome.effectiveFailureClass)
        assertEquals(errorType, outcome.errorType)
    }

    fun vaultDeleteRequest(
        credentialsId: String = "local-9",
        vaultCredentialId: String = "cred-1",
        candidates: List<ApiModelAssetUi> = listOf(draftUi(credentialsId = credentialsId, vaultId = vaultCredentialId)),
        provider: ApiProvider? =
            resolveVaultDeleteProvider(
                candidates = candidates,
                credentialsId = credentialsId,
                vaultCredentialId = vaultCredentialId,
            ),
    ): VaultDeleteRequest =
        VaultDeleteRequest(
            credentialsId = ApiCredentialsId(credentialsId),
            vaultCredentialId = vaultCredentialId,
            provider = provider,
        )

    fun domainAsset(
        id: String,
        alias: String,
        provider: ApiProvider = ApiProvider.OPENAI,
    ): ApiModelAsset =
        ApiModelAsset(
            credentials =
                ApiCredentials(
                    id = ApiCredentialsId(id),
                    displayName = "Main",
                    provider = provider,
                    credentialAlias = alias,
                    encryptedApiKey = null,
                ),
            configurations = emptyList(),
        )

    fun draftUi(
        credentialsId: String = "",
        provider: ApiProvider = ApiProvider.OPENAI,
        vaultId: String? = null,
        baseUrl: String? = null,
    ): ApiModelAssetUi =
        ApiModelAssetUi(
            credentialsId = credentialsId,
            displayName = "Main",
            provider = provider.toAssignmentUi(),
            baseUrl = baseUrl,
            credentialAlias = vaultId?.let(ByokVaultCredentialMarker::aliasFor) ?: "",
            configurations = emptyList(),
            byokVaultCredentialId = vaultId,
        )

    fun seededVaultRepository(): FakeApiModelPort =
        FakeApiModelPort().apply {
            seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("local-9"),
                        displayName = "Main",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = ByokVaultCredentialMarker.aliasFor("cred-1"),
                        encryptedApiKey = null,
                    ),
                ),
            )
        }
}
