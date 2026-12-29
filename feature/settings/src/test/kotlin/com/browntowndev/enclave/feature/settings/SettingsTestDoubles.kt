package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialOutcome
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveFailedDownloadShasUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.inference.GetProvidedMonthlyUsageUseCase
import com.browntowndev.enclave.application.usecase.media.DeleteMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetModelPacksForSettingsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ModelPackSettingsRow
import com.browntowndev.enclave.application.usecase.modelconfig.ObserveActiveUtilityModelsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import com.browntowndev.enclave.application.usecase.security.AdoptCloudVaultUseCase
import com.browntowndev.enclave.application.usecase.security.BootstrapCloudVaultFromLocalUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DetectVaultReconciliationStateUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.application.usecase.security.UnlockVaultFromStoredMetadataUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultUseCase
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraft
import com.browntowndev.enclave.application.usecase.settings.ApiProviderDraftSaveResult
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.application.usecase.settings.ClearCacConfigUseCase
import com.browntowndev.enclave.application.usecase.settings.ClearCacMcpPasswordUseCase
import com.browntowndev.enclave.application.usecase.settings.ClearExaApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.ClearTavilyApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.ClearXApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteAccountUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteAllArtifactsUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteAllChatsUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteAllMediaUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteAllMemoriesUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteLiveVoiceProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.DeleteTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.DiscoverApiModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ExecuteModelDeletionWithReassignmentUseCase
import com.browntowndev.enclave.application.usecase.settings.GetLiveVoiceProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.GetRestorableLocalModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetSettingsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.application.usecase.settings.LocalModelPresetDraft
import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.settings.ObserveByokEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveLocalEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetByokModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.SetLocalModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaEnabledModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SetProvidedMediaModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.application.usecase.settings.PrepareModelDeletionUseCase
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.application.usecase.settings.ResolvedAssignedModelSelection
import com.browntowndev.enclave.application.usecase.settings.SaveApiPresetUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveApiProviderDraftUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveCacConfigUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveCacMcpPasswordUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveExaApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveLiveVoiceProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveLocalModelPresetUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTavilyApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveTtsProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.SaveXApiKeyUseCase
import com.browntowndev.enclave.application.usecase.settings.SetModelEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.TestApiProviderConnectionUseCase
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.application.usecase.settings.UpdateAllowMemoriesUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateAutomaticErrorTrackingEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateBackgroundInferenceEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateCustomPromptTextUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateCustomizationEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateDictationStyleUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateHapticResponseUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateSearchEnabledUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateSearchProviderUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateSelectedPromptOptionUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateShowSearchProviderSwitchAlertUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateThemeUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateTranscriptionModeUseCase
import com.browntowndev.enclave.application.usecase.settings.UpdateXSearchEnabledUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveUsageSpendSummaryUseCase
import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeFetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.core.testing.FakeFetchApiProviderModelsUseCase
import com.browntowndev.enclave.core.testing.FakeInferenceTelemetryPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeProvidedMonthlyUsagePort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.config.UtilityModelMetadata
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Recording [ViewModelErrorHandler] fake for settings tests (ENC-28): the
 * canonical :core:support:testing fake.
 */
typealias FakeViewModelErrorHandler = com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler

/** Flow-backed [GetSettingsUseCase] fake (ENC-28). */
class FakeGetSettingsUseCase : GetSettingsUseCase(FakeSettingsPort()) {
    var flow: Flow<SettingsData> = MutableStateFlow(SettingsData())

    override fun invoke(): Flow<SettingsData> = flow
}

/** Flow-backed [GetLocalModelAssetsUseCase] fake (ENC-28). */
class FakeGetLocalModelAssetsUseCase : GetLocalModelAssetsUseCase {
    var flow: Flow<List<LocalModelAsset>> = MutableStateFlow(emptyList())
    var softDeleted: List<LocalModelAsset> = emptyList()

    override fun invoke(): Flow<List<LocalModelAsset>> = flow

    override suspend fun getSoftDeletedModels(): List<LocalModelAsset> = softDeleted
}

/** Result-backed [GetRestorableLocalModelsUseCase] fake (ENC-28). */
class FakeGetRestorableLocalModelsUseCase :
    GetRestorableLocalModelsUseCase(
        com.browntowndev.enclave.application.usecase.modelconfig
            .GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
    ) {
    var result: List<LocalModelAsset> = emptyList()

    override suspend fun invoke(): List<LocalModelAsset> = result
}

/** Flow-backed [GetApiModelAssetsUseCase] fake (ENC-28). */
class FakeGetApiModelAssetsUseCase : GetApiModelAssetsUseCase {
    var flow: Flow<List<ApiModelAsset>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<ApiModelAsset>> = flow
}

/** Flow-backed [GetDefaultModelsUseCase] fake (ENC-28). */
class FakeGetDefaultModelsUseCase : GetDefaultModelsUseCase {
    var flow: Flow<List<DefaultModelAssignment>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<DefaultModelAssignment>> = flow
}

/** Flow-backed [GetTtsProvidersUseCase] fake (ENC-28). */
class FakeGetTtsProvidersUseCase : GetTtsProvidersUseCase(FakeTtsProviderPort()) {
    var flow: Flow<List<TtsProviderAsset>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<TtsProviderAsset>> = flow
}

/** Flow-backed [GetMediaProvidersUseCase] fake (ENC-28). */
class FakeGetMediaProvidersUseCase : GetMediaProvidersUseCase(FakeMediaProviderPort()) {
    var flow: Flow<List<MediaProviderAsset>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<MediaProviderAsset>> = flow
}

/** Flow-backed [GetLiveVoiceProvidersUseCase] fake (ENC-28). */
class FakeGetLiveVoiceProvidersUseCase :
    GetLiveVoiceProvidersUseCase(
        com.browntowndev.enclave.core.testing
            .FakeLiveVoiceProviderRepository(),
    ) {
    var flow: Flow<List<LiveVoiceProviderAsset>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<LiveVoiceProviderAsset>> = flow
}

/** StateFlow-backed [GetAuthStateUseCase] fake (ENC-28). */
class FakeGetAuthStateUseCase : GetAuthStateUseCase(FakeAuthManager()) {
    val authState = MutableStateFlow<AuthState>(AuthState.Loading)

    override fun invoke(): MutableStateFlow<AuthState> = authState
}

/** Flow-backed [ObserveActiveUtilityModelsUseCase] fake (ENC-28). */
class FakeObserveActiveUtilityModelsUseCase : ObserveActiveUtilityModelsUseCase(FakeUtilityModelPort()) {
    var flow: Flow<List<UtilityModelMetadata>> = MutableStateFlow(emptyList())

    override fun invoke(): Flow<List<UtilityModelMetadata>> = flow
}

/** Result-backed [GetProvidedMonthlyUsageUseCase] fake (ENC-1155). */
class FakeGetProvidedMonthlyUsageUseCase(
    var result: ProvidedMonthlyUsageResult = ProvidedMonthlyUsageResult.SignedOut,
) : GetProvidedMonthlyUsageUseCase(FakeProvidedMonthlyUsagePort()) {
    var invocationCount = 0

    var cancellationCount = 0

    /** When true, invoke suspends until cancelled (records the cancellation). */
    var hangUntilCancelled = false

    override suspend fun invoke(): ProvidedMonthlyUsageResult {
        invocationCount++
        if (hangUntilCancelled) {
            try {
                awaitCancellation()
            } catch (e: CancellationException) {
                cancellationCount++
                throw e
            }
        }
        return result
    }
}

/** Flow-backed [ObserveUsageSpendSummaryUseCase] fake (ENC-28). */
class FakeObserveUsageSpendSummaryUseCase : ObserveUsageSpendSummaryUseCase(FakeInferenceTelemetryPort()) {
    var flowFactory: (UsagePeriod) -> Flow<UsageSpendSummary> = { MutableStateFlow(nullUsageSpendSummary(it)) }

    override fun invoke(period: UsagePeriod): Flow<UsageSpendSummary> = flowFactory(period)
}

private fun nullUsageSpendSummary(period: UsagePeriod): UsageSpendSummary =
    UsageSpendSummary(
        period = period,
        periodStartUtcMs = null,
        periodEndUtcMs = null,
        totalCostUsd = java.math.BigDecimal.ZERO,
        telemetryBackedTurnCount = 0,
        missingCostTurnCount = 0,
        providerBreakdown = emptyList(),
    )

/** Recording [UpdateThemeUseCase] fake (ENC-28). */
class FakeUpdateThemeUseCase : UpdateThemeUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<AppTheme>()
    var failure: Throwable? = null

    override suspend fun invoke(theme: AppTheme) {
        calls += theme
        failure?.let { throw it }
    }
}

/** Recording [UpdateHapticResponseUseCase] fake (ENC-28). */
class FakeUpdateHapticResponseUseCase : UpdateHapticResponseUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
    }
}

/** Recording [UpdateCustomizationEnabledUseCase] fake (ENC-28). */
class FakeUpdateCustomizationEnabledUseCase : UpdateCustomizationEnabledUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
    }
}

/** Recording [UpdateSelectedPromptOptionUseCase] fake (ENC-28). */
class FakeUpdateSelectedPromptOptionUseCase : UpdateSelectedPromptOptionUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<SystemPromptOption>()

    override suspend fun invoke(option: SystemPromptOption) {
        calls += option
    }
}

/** Recording [UpdateCustomPromptTextUseCase] fake (ENC-28). */
class FakeUpdateCustomPromptTextUseCase : UpdateCustomPromptTextUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<String>()

    override suspend fun invoke(text: String) {
        calls += text
    }
}

/** Recording [UpdateAllowMemoriesUseCase] fake (ENC-28). */
class FakeUpdateAllowMemoriesUseCase : UpdateAllowMemoriesUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()
    var failure: Throwable? = null

    override suspend fun invoke(allowed: Boolean) {
        calls += allowed
        failure?.let { throw it }
    }
}

/** Recording [UpdateSearchEnabledUseCase] fake (ENC-28). */
class FakeUpdateSearchEnabledUseCase : UpdateSearchEnabledUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
    }
}

/** Recording [UpdateSearchProviderUseCase] fake (ENC-28). */
class FakeUpdateSearchProviderUseCase : UpdateSearchProviderUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<SearchProvider>()

    override suspend fun invoke(provider: SearchProvider) {
        calls += provider
    }
}

/** Recording [SaveTavilyApiKeyUseCase] fake (ENC-28). */
class FakeSaveTavilyApiKeyUseCase : SaveTavilyApiKeyUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<String>()

    override suspend fun invoke(apiKey: String) {
        calls += apiKey
    }
}

/** Recording [ClearTavilyApiKeyUseCase] fake (ENC-28). */
class FakeClearTavilyApiKeyUseCase : ClearTavilyApiKeyUseCase(FakeSettingsPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [SaveExaApiKeyUseCase] fake (ENC-28). */
class FakeSaveExaApiKeyUseCase : SaveExaApiKeyUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<String>()

    override suspend fun invoke(apiKey: String) {
        calls += apiKey
    }
}

/** Recording [ClearExaApiKeyUseCase] fake (ENC-28). */
class FakeClearExaApiKeyUseCase : ClearExaApiKeyUseCase(FakeSettingsPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [UpdateXSearchEnabledUseCase] fake (ENC-28). */
class FakeUpdateXSearchEnabledUseCase : UpdateXSearchEnabledUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
    }
}

/** Recording [SaveXApiKeyUseCase] fake (ENC-28). */
class FakeSaveXApiKeyUseCase : SaveXApiKeyUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<String>()

    override suspend fun invoke(apiKey: String) {
        calls += apiKey
    }
}

/** Recording [ClearXApiKeyUseCase] fake (ENC-28). */
class FakeClearXApiKeyUseCase : ClearXApiKeyUseCase(FakeSettingsPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [UpdateShowSearchProviderSwitchAlertUseCase] fake (ENC-28). */
class FakeUpdateShowSearchProviderSwitchAlertUseCase : UpdateShowSearchProviderSwitchAlertUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(show: Boolean) {
        calls += show
    }
}

/** Recording [UpdateBackgroundInferenceEnabledUseCase] fake (ENC-28). */
class FakeUpdateBackgroundInferenceEnabledUseCase : UpdateBackgroundInferenceEnabledUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
    }
}

/** Recording [UpdateTranscriptionModeUseCase] fake (ENC-1157). */
class FakeUpdateTranscriptionModeUseCase : UpdateTranscriptionModeUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<TranscriptionMode>()

    override suspend fun invoke(mode: TranscriptionMode) {
        calls += mode
    }
}

/** Recording [UpdateDictationStyleUseCase] fake (ENC-1157). */
class FakeUpdateDictationStyleUseCase : UpdateDictationStyleUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<DictationStyle>()

    override suspend fun invoke(style: DictationStyle) {
        calls += style
    }
}

/** Recording [UpdateAutomaticErrorTrackingEnabledUseCase] fake (ENC-28). */
class FakeUpdateAutomaticErrorTrackingEnabledUseCase : UpdateAutomaticErrorTrackingEnabledUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<Boolean>()
    var failure: Throwable? = null

    override suspend fun invoke(enabled: Boolean) {
        calls += enabled
        failure?.let { throw it }
    }
}

/** Recording [SaveCacMcpPasswordUseCase] fake (ENC-380). */
class FakeSaveCacMcpPasswordUseCase : SaveCacMcpPasswordUseCase(FakeCacCredentialPort()) {
    val calls = mutableListOf<String>()

    override suspend fun invoke(password: String) {
        calls += password
    }
}

/** Recording [ClearCacMcpPasswordUseCase] fake (ENC-380). */
class FakeClearCacMcpPasswordUseCase : ClearCacMcpPasswordUseCase(FakeCacCredentialPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [SaveCacConfigUseCase] fake (ENC-380). */
class FakeSaveCacConfigUseCase : SaveCacConfigUseCase(FakeSettingsPort()) {
    val calls = mutableListOf<CacConfig>()

    override suspend fun invoke(config: CacConfig) {
        calls += config
    }
}

/** Recording [ClearCacConfigUseCase] fake (ENC-380). */
class FakeClearCacConfigUseCase : ClearCacConfigUseCase(FakeSettingsPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [SaveLocalModelPresetUseCase] fake (ENC-28). */
class FakeSaveLocalModelPresetUseCase :
    SaveLocalModelPresetUseCase(
        com.browntowndev.enclave.application.usecase.modelconfig
            .SaveLocalModelConfigurationUseCaseImpl(FakeLocalModelPort()),
    ) {
    val calls = mutableListOf<Pair<LocalModelId, LocalModelPresetDraft>>()
    var result: Result<LocalModelConfigurationId> = Result.success(LocalModelConfigurationId("preset-1"))

    override suspend fun invoke(
        localModelId: LocalModelId,
        draft: LocalModelPresetDraft,
    ): Result<LocalModelConfigurationId> {
        calls += localModelId to draft
        return result
    }
}

/** Recording [ReDownloadModelUseCase] fake (ENC-28). */
class FakeReDownloadModelUseCase :
    ReDownloadModelUseCase(
        FakeLocalModelPort(),
        FakeDownloadWorkSchedulerPort(),
        com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase(
            FakeModelConfigFetcher(),
        ),
        com.browntowndev.enclave.core.testing
            .FakeOptionalPackDecisionPort(),
    ) {
    val calls = mutableListOf<LocalModelId>()
    var result: Result<ScheduledDownload> =
        Result.failure(IllegalStateException("FakeReDownloadModelUseCase.result not set"))

    override suspend fun invoke(modelId: LocalModelId): Result<ScheduledDownload> {
        calls += modelId
        return result
    }
}

/** Recording [ReDownloadModelPackUseCase] fake (ENC-28). */
class FakeReDownloadModelPackUseCase :
    ReDownloadModelPackUseCase(
        FakeDownloadWorkSchedulerPort(),
        com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase(
            FakeModelPackVerifierPort(),
            com.browntowndev.enclave.application.usecase.download
                .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
            FakeLocalImageGenerationCapability(),
        ),
        com.browntowndev.enclave.application.usecase.download
            .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
        com.browntowndev.enclave.core.testing
            .FakeOptionalPackDecisionPort(),
    ) {
    val calls = mutableListOf<String>()
    var result: Result<List<ScheduledDownload>> = Result.success(emptyList())

    override suspend fun invoke(packId: String): Result<List<ScheduledDownload>> {
        calls += packId
        return result
    }
}

/** Fake [ObserveOptionalPackDecisionsUseCase] backed by an [OptionalPackDecisionPort]. */
class FakeObserveOptionalPackDecisionsUseCase(
    optionalPackDecisionPort: OptionalPackDecisionPort =
        com.browntowndev.enclave.core.testing
            .FakeOptionalPackDecisionPort(),
) : ObserveOptionalPackDecisionsUseCase(optionalPackDecisionPort)

/** Fake [ObserveFailedDownloadShasUseCase] backed by a [ModelDownloadOrchestratorPort]. */
class FakeObserveFailedDownloadShasUseCase(
    modelDownloadOrchestrator: com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort =
        com.browntowndev.enclave.core.testing.download
            .FakeModelDownloadOrchestrator(),
) : ObserveFailedDownloadShasUseCase(modelDownloadOrchestrator)

/** Result-backed [GetModelPacksForSettingsUseCase] fake (ENC-28). */
class FakeGetModelPacksForSettingsUseCase :
    GetModelPacksForSettingsUseCase(
        com.browntowndev.enclave.application.usecase.download
            .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
        com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase(
            FakeModelPackVerifierPort(),
            com.browntowndev.enclave.application.usecase.download
                .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
            FakeLocalImageGenerationCapability(),
        ),
        FakeModelPackVerifierPort(),
        FakeLocalModelPort(),
        FakeUtilityModelPort(),
        FakeLocalImageGenerationCapability(),
        com.browntowndev.enclave.core.testing
            .FakeOptionalPackDecisionPort(),
    ) {
    var result: List<ModelPackSettingsRow> = emptyList()
    var lastFailedDownloadShas: Set<String>? = null

    override suspend fun invoke(failedDownloadShas: Set<String>): List<ModelPackSettingsRow> {
        lastFailedDownloadShas = failedDownloadShas
        return result
    }
}

/** Result-backed [GetLocalModelPresenceForSettingsUseCase] fake (ENC-911). */
class FakeGetLocalModelPresenceForSettingsUseCase :
    com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelPresenceForSettingsUseCase(
        FakeModelPackVerifierPort(),
        FakeLocalImageGenerationCapability(),
    ) {
    var result: Map<LocalModelId, com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow> =
        emptyMap()
    var lastFailedDownloadShas: Set<String>? = null
    var lastAssets: List<com.browntowndev.enclave.domain.model.config.LocalModelAsset>? = null

    override suspend fun invoke(
        assets: List<com.browntowndev.enclave.domain.model.config.LocalModelAsset>,
        failedDownloadShas: Set<String>,
    ): Map<LocalModelId, com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow> {
        lastAssets = assets
        lastFailedDownloadShas = failedDownloadShas
        return result
    }
}

/** Recording [SaveApiProviderDraftUseCase] fake (ENC-28). */
class FakeSaveApiProviderDraftUseCase :
    SaveApiProviderDraftUseCase(
        com.browntowndev.enclave.application.usecase.byok
            .SaveApiCredentialsUseCaseImpl(FakeApiModelPort()),
        com.browntowndev.enclave.application.usecase.byok
            .SaveApiModelConfigurationUseCaseImpl(FakeApiModelPort()),
        com.browntowndev.enclave.application.usecase.byok
            .GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        FakeApiModelPort(),
    ) {
    val calls = mutableListOf<ApiProviderDraft>()
    var result: Result<ApiProviderDraftSaveResult> =
        Result.failure(IllegalStateException("FakeSaveApiProviderDraftUseCase.result not set"))

    // ENC-1165: when set, invoke suspends until the gate completes, so a
    // test can observe the in-flight save and tap Save again mid-flight.
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun invoke(draft: ApiProviderDraft): Result<ApiProviderDraftSaveResult> {
        calls += draft
        gate?.await()
        return result
    }
}

/** Recording fake for vault enrollment (ENC-1159); returns canned metadata. */
class FakeEnrollByokVaultCredentialUseCase(
    var result: ByokVaultCredential =
        ByokVaultCredential(id = "cred-1", provider = ApiProvider.OPENAI, label = "Main", createdAtMs = 42L),
) : EnrollByokVaultCredentialUseCase {
    data class Args(
        val provider: ApiProvider,
        val label: String,
        val apiKey: String,
        val existingCredentialsId: ApiCredentialsId?,
        val baseUrl: String?,
        val previousCredentialAlias: String? = null,
    )

    val calls = mutableListOf<Args>()
    var failure: Throwable? = null

    override suspend fun invoke(
        provider: ApiProvider,
        label: String,
        apiKey: String,
        existingCredentialsId: ApiCredentialsId?,
        baseUrl: String?,
        previousCredentialAlias: String?,
    ): ByokVaultCredential {
        calls += Args(provider, label, apiKey, existingCredentialsId, baseUrl, previousCredentialAlias)
        failure?.let { throw it }
        return result
    }
}

/** Recording fake for the shared BYOK save (ENC-1345); returns canned enroll metadata. */
class FakeSaveByokCredentialUseCase(
    var result: SaveByokCredentialOutcome =
        SaveByokCredentialOutcome.Enrolled(
            metadata =
                ByokVaultCredential(id = "cred-1", provider = ApiProvider.OPENAI, label = "Main", createdAtMs = 42L),
            localCredentialsId = ApiCredentialsId("fake-creds"),
        ),
) : SaveByokCredentialUseCase {
    data class Args(
        val credentials: ApiCredentials,
        val apiKey: String,
        val isSignedIn: Boolean,
    )

    val calls = mutableListOf<Args>()
    var failure: Throwable? = null

    override suspend operator fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        isSignedIn: Boolean,
    ): SaveByokCredentialOutcome {
        calls += Args(credentials, apiKey, isSignedIn)
        failure?.let { throw it }
        return result
    }
}

/** Recording fake for vault deletion (ENC-1159). */
class FakeDeleteByokVaultCredentialUseCase : DeleteByokVaultCredentialUseCase {
    val calls = mutableListOf<String>()
    var failure: Throwable? = null

    override suspend fun invoke(vaultCredentialId: String) {
        calls += vaultCredentialId
        failure?.let { throw it }
    }
}

/** Recording [SaveApiPresetUseCase] fake (ENC-28). */
class FakeSaveApiPresetUseCase :
    SaveApiPresetUseCase(
        com.browntowndev.enclave.application.usecase.byok
            .SaveApiModelConfigurationUseCaseImpl(FakeApiModelPort()),
    ) {
    data class Args(
        val provider: ApiProvider,
        val parentCredentialsId: ApiCredentialsId,
        val defaultReasoningEffort: ApiReasoningEffort?,
        val draft: com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft,
    )

    val calls = mutableListOf<Args>()
    var result: Result<ApiModelConfigurationId> = Result.success(ApiModelConfigurationId("preset-1"))

    override suspend fun invoke(
        provider: ApiProvider,
        parentCredentialsId: ApiCredentialsId,
        defaultReasoningEffort: ApiReasoningEffort?,
        draft: com.browntowndev.enclave.application.usecase.settings.ApiPresetDraft,
    ): Result<ApiModelConfigurationId> {
        calls += Args(provider, parentCredentialsId, defaultReasoningEffort, draft)
        return result
    }
}

/** Recording [DiscoverApiModelsUseCase] fake (ENC-28). */
class FakeDiscoverApiModelsUseCase :
    DiscoverApiModelsUseCase(FakeFetchApiProviderModelsUseCase(), FakeFetchApiProviderModelDetailUseCase()) {
    val calls = mutableListOf<ApiModelDiscoveryRequest>()
    var result: ApiModelDiscoveryResult =
        ApiModelDiscoveryResult(
            models = emptyList(),
            scope =
                com.browntowndev.enclave.application.usecase.settings
                    .ApiModelDiscoveryScope(ApiProvider.OPENAI, "", null),
        )

    var failure: Throwable? = null

    override suspend fun invoke(request: ApiModelDiscoveryRequest): ApiModelDiscoveryResult {
        calls += request
        failure?.let { throw it }
        return result
    }
}

/** Recording [TestApiProviderConnectionUseCase] fake (ENC-28). */
class FakeTestApiProviderConnectionUseCase : TestApiProviderConnectionUseCase(FakeFetchApiProviderModelsUseCase()) {
    data class Args(
        val provider: ApiProvider,
        val currentApiKey: String,
        val credentialAlias: String?,
        val baseUrl: String?,
    )

    val calls = mutableListOf<Args>()
    var result: Result<Unit> = Result.success(Unit)

    /** Returned as [Result.failure], matching the real use case contract (ENC-1184 fix pass). */
    var failure: Throwable? = null

    /** Thrown directly, for pinning the coordinator launch-handler throw path only. */
    var throwFailure: Throwable? = null

    override suspend fun invoke(
        provider: ApiProvider,
        currentApiKey: String,
        credentialAlias: String?,
        baseUrl: String?,
    ): Result<Unit> {
        calls += Args(provider, currentApiKey, credentialAlias, baseUrl)
        throwFailure?.let { throw it }
        return failure?.let { Result.failure(it) } ?: result
    }
}

/** Recording [ClearDefaultModelUseCase] fake (ENC-28). */
class FakeClearDefaultModelUseCase : ClearDefaultModelUseCase(FakeDefaultModelPort()) {
    val calls = mutableListOf<ModelType>()

    /** Optional hook run inside invoke (cross-fake ordering assertions). */
    var onInvoke: (() -> Unit)? = null

    override suspend fun invoke(modelType: ModelType) {
        calls += modelType
        onInvoke?.invoke()
    }
}

/** Result-backed [ResolveAssignedModelSelectionUseCase] fake (ENC-28). */
class FakeResolveAssignedModelSelectionUseCase :
    ResolveAssignedModelSelectionUseCase(
        com.browntowndev.enclave.application.usecase.byok
            .GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
        com.browntowndev.enclave.application.usecase.modelconfig
            .GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
        com.browntowndev.enclave.application.usecase.byok
            .GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        GetTtsProvidersUseCase(FakeTtsProviderPort()),
        GetLiveVoiceProvidersUseCase(
            com.browntowndev.enclave.core.testing
                .FakeLiveVoiceProviderRepository(),
        ),
    ) {
    var result: ResolvedAssignedModelSelection? = null
    val calls = mutableListOf<ModelType>()

    override suspend fun invoke(modelType: ModelType): ResolvedAssignedModelSelection? {
        calls += modelType
        return result
    }
}

/** Result-backed [PrepareModelDeletionUseCase] fake (ENC-28). */
class FakePrepareModelDeletionUseCase :
    PrepareModelDeletionUseCase(
        com.browntowndev.enclave.application.usecase.byok
            .GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
        com.browntowndev.enclave.application.usecase.modelconfig
            .GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
        com.browntowndev.enclave.application.usecase.byok
            .GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase(
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeModelFileScanner(),
            FakeApiModelPort(),
            FakeLocalEnabledModelsPort(),
            FakeByokEnabledModelsPort(),
        ),
        com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCaseImpl(
            FakeApiModelPort(),
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeTransactionProvider(),
        ),
        com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCaseImpl(
            FakeApiModelPort(),
            FakeDefaultModelPort(),
            FakeTransactionProvider(),
            FakeByokEnabledModelsPort(),
            FakeLocalEnabledModelsPort(),
        ),
        com.browntowndev.enclave.application.usecase.download
            .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
        GetMediaProvidersUseCase(FakeMediaProviderPort()),
    ) {
    var result: PreparedModelDeletion? = null
    val calls = mutableListOf<ModelDeletionTarget>()

    override suspend fun invoke(target: ModelDeletionTarget): PreparedModelDeletion {
        calls += target
        return result ?: error("FakePrepareModelDeletionUseCase.result not set")
    }
}

/** Recording [ExecuteModelDeletionWithReassignmentUseCase] fake (ENC-28). */
class FakeExecuteModelDeletionWithReassignmentUseCase :
    ExecuteModelDeletionWithReassignmentUseCase(
        com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase(
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeModelFileScanner(),
            FakeApiModelPort(),
            FakeLocalEnabledModelsPort(),
            FakeByokEnabledModelsPort(),
        ),
        com.browntowndev.enclave.application.usecase.modelconfig
            .DeleteLocalModelConfigurationUseCaseImpl(FakeLocalModelPort()),
        com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCaseImpl(
            FakeApiModelPort(),
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeTransactionProvider(),
        ),
        com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCaseImpl(
            FakeApiModelPort(),
            FakeDefaultModelPort(),
            FakeTransactionProvider(),
            FakeByokEnabledModelsPort(),
            FakeLocalEnabledModelsPort(),
        ),
        FakeSetDefaultModelUseCase(),
        com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase(
            com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase(
                FakeLocalModelPort(),
                FakeDefaultModelPort(),
                FakeModelFileScanner(),
                FakeApiModelPort(),
                FakeLocalEnabledModelsPort(),
                FakeByokEnabledModelsPort(),
            ),
            FakeUtilityModelPort(),
            FakeModelFileScanner(),
            com.browntowndev.enclave.application.usecase.download
                .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
            com.browntowndev.enclave.core.testing
                .FakeOptionalPackDecisionPort(),
        ),
    ) {
    data class Args(
        val target: ModelDeletionTarget,
        val modelTypesNeedingReassignment: List<ModelType>,
        val replacementLocalConfigId: LocalModelConfigurationId?,
        val replacementApiConfigId: ApiModelConfigurationId?,
        val replacementMediaProviderId: MediaProviderId?,
    )

    val calls = mutableListOf<Args>()
    var result: Result<Unit> = Result.success(Unit)
    var onInvoke: (() -> Unit)? = null

    override suspend fun invoke(
        target: ModelDeletionTarget,
        modelTypesNeedingReassignment: List<ModelType>,
        replacementLocalConfigId: LocalModelConfigurationId?,
        replacementApiConfigId: ApiModelConfigurationId?,
        replacementMediaProviderId: MediaProviderId?,
    ): Result<Unit> {
        calls += Args(target, modelTypesNeedingReassignment, replacementLocalConfigId, replacementApiConfigId, replacementMediaProviderId)
        onInvoke?.invoke()
        return result
    }
}

/** Recording [DeleteModelPackUseCase] fake (ENC-28). */
class FakeDeleteModelPackUseCase :
    com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase(
        com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase(
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeModelFileScanner(),
            FakeApiModelPort(),
            FakeLocalEnabledModelsPort(),
            FakeByokEnabledModelsPort(),
        ),
        FakeUtilityModelPort(),
        FakeModelFileScanner(),
        com.browntowndev.enclave.application.usecase.download
            .ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
        com.browntowndev.enclave.core.testing
            .FakeOptionalPackDecisionPort(),
    ) {
    data class Args(
        val packId: String,
        val replacementLocalConfigId: LocalModelConfigurationId?,
        val replacementApiConfigId: ApiModelConfigurationId?,
        val replacementMediaProviderId: MediaProviderId?,
    )

    val calls = mutableListOf<Args>()
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(
        packId: String,
        replacementLocalConfigId: LocalModelConfigurationId?,
        replacementApiConfigId: ApiModelConfigurationId?,
        replacementMediaProviderId: MediaProviderId?,
    ): Result<Unit> {
        calls += Args(packId, replacementLocalConfigId, replacementApiConfigId, replacementMediaProviderId)
        return result
    }
}

/** Recording [SaveTtsProviderUseCase] fake (ENC-28). */
class FakeSaveTtsProviderUseCase : SaveTtsProviderUseCase(FakeTtsProviderPort()) {
    val calls = mutableListOf<TtsProviderDraft>()
    var result: Result<TtsProviderId> = Result.success(TtsProviderId("tts-1"))

    override suspend fun invoke(draft: TtsProviderDraft): Result<TtsProviderId> {
        calls += draft
        return result
    }
}

/** Recording [DeleteTtsProviderUseCase] fake (ENC-28). */
class FakeDeleteTtsProviderUseCase : DeleteTtsProviderUseCase(FakeTtsProviderPort()) {
    val calls = mutableListOf<TtsProviderId>()

    override suspend fun invoke(id: TtsProviderId) {
        calls += id
    }
}

/** Recording [SaveLiveVoiceProviderUseCase] fake (ENC-28). */
class FakeSaveLiveVoiceProviderUseCase :
    SaveLiveVoiceProviderUseCase(
        com.browntowndev.enclave.core.testing
            .FakeLiveVoiceProviderRepository(),
    ) {
    val calls = mutableListOf<com.browntowndev.enclave.application.usecase.settings.LiveVoiceProviderDraft>()
    var result: Result<LiveVoiceProviderId> = Result.success(LiveVoiceProviderId("lv-1"))

    override suspend fun invoke(
        draft: com.browntowndev.enclave.application.usecase.settings.LiveVoiceProviderDraft,
    ): Result<LiveVoiceProviderId> {
        calls += draft
        return result
    }
}

/** Recording [DeleteLiveVoiceProviderUseCase] fake (ENC-28). */
class FakeDeleteLiveVoiceProviderUseCase :
    DeleteLiveVoiceProviderUseCase(
        com.browntowndev.enclave.core.testing
            .FakeLiveVoiceProviderRepository(),
    ) {
    val calls = mutableListOf<LiveVoiceProviderId>()

    /** Optional hook run inside invoke (cross-fake ordering assertions). */
    var onInvoke: (() -> Unit)? = null

    override suspend fun invoke(id: LiveVoiceProviderId) {
        calls += id
        onInvoke?.invoke()
    }
}

/** Recording [SaveMediaProviderUseCase] fake (ENC-28). */
class FakeSaveMediaProviderUseCase : SaveMediaProviderUseCase(FakeMediaProviderPort()) {
    val calls = mutableListOf<Pair<MediaProviderAsset, String?>>()

    override suspend fun invoke(
        asset: MediaProviderAsset,
        apiKey: String?,
    ): MediaProviderId {
        calls += asset to apiKey
        return asset.id
    }
}

/** Recording [DeleteMediaProviderUseCase] fake (ENC-28). */
class FakeDeleteMediaProviderUseCase : DeleteMediaProviderUseCase(FakeMediaProviderPort()) {
    val calls = mutableListOf<MediaProviderId>()

    override suspend fun invoke(id: MediaProviderId) {
        calls += id
    }
}

/** Recording [LoginWithGoogleUseCase] fake (ENC-28). */
class FakeLoginWithGoogleUseCase :
    LoginWithGoogleUseCase(
        FakeAuthManager(),
        com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase(FakeSettingsPort()),
    ) {
    var callCount = 0
    var result: Result<UserProfile> =
        Result.failure(IllegalStateException("FakeLoginWithGoogleUseCase.result not set"))

    override suspend fun invoke(): Result<UserProfile> {
        callCount++
        return result
    }
}

/** Recording [LogoutUseCase] fake (ENC-28). */
class FakeLogoutUseCase :
    LogoutUseCase(
        FakeAuthManager(),
        FakeCleanupRepository(),
        FakeCloudSyncPort(),
        com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase(
            com.browntowndev.enclave.application.usecase.modelconfig
                .GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
            com.browntowndev.enclave.application.usecase.byok
                .GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
            FakeSetDefaultModelUseCase(),
            com.browntowndev.enclave.application.usecase.byok
                .GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
            GetTtsProvidersUseCase(FakeTtsProviderPort()),
            GetMediaProvidersUseCase(FakeMediaProviderPort()),
            FakeLocalImageGenerationCapability(),
            com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase(
                com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort(),
            com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort(),
            ),
        ),
        FakeCryptoManagerPort(),
        com.browntowndev.enclave.core.testing
            .FakeBiometricPort(),
        FakeVaultMetadataPort(),
        EnabledModelsGuard(FakeEnabledModelsPort()),
        com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort(),
        ByokEnabledModelsGuard(FakeByokEnabledModelsPort()),
        LocalEnabledModelsGuard(FakeLocalEnabledModelsPort()),
        FakeSettingsPort(),
    ) {
    var callCount = 0
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(): Result<Unit> {
        callCount++
        return result
    }
}

/** Recording [CreateVaultUseCase] fake (ENC-28), mirroring the app migration's. */
class FakeCreateVaultUseCase(
    private val events: MutableList<String>? = null,
) : CreateVaultUseCase(FakeCryptoManagerPort()) {
    val calls = mutableListOf<Pair<String, ByteArray>>()
    var result: Result<ByteArray> = Result.success(byteArrayOf(1, 2, 3))

    override suspend fun invoke(
        password: String,
        salt: ByteArray,
    ): Result<ByteArray> {
        calls += password to salt
        events?.add("create")
        return result
    }
}

/** Recording [UnlockVaultFromStoredMetadataUseCase] fake (ENC-28). */
class FakeUnlockVaultFromStoredMetadataUseCase(
    private val events: MutableList<String>? = null,
) : UnlockVaultFromStoredMetadataUseCase(
        UnlockVaultUseCase(FakeCryptoManagerPort(), FakeApiModelPort(), FakeApiKeyProvider()),
        FakeCryptoManagerPort(),
        FakeVaultMetadataPort(),
        FakeCloudSyncPort(),
    ) {
    val calls = mutableListOf<String>()
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(password: String): Result<Unit> {
        calls += password
        events?.add("unlock")
        return result
    }
}

/** Recording [DetectVaultReconciliationStateUseCase] fake (ENC-28), mirroring the app migration's. */
class FakeDetectVaultReconciliationStateUseCase(
    private val events: MutableList<String>? = null,
) : DetectVaultReconciliationStateUseCase(FakeCryptoManagerPort(), FakeVaultMetadataPort(), FakeCloudSyncPort()) {
    var result: Result<com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome> =
        Result.success(com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome.NoCloudVault)
    val calls = mutableListOf<String>()

    override suspend fun invoke(
        password: String,
    ): Result<com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome> {
        calls += password
        events?.add("detect")
        return result
    }
}

/** Recording [AdoptCloudVaultUseCase] fake (ENC-28), mirroring the app migration's. */
class FakeAdoptCloudVaultUseCase(
    private val events: MutableList<String>? = null,
) :
    AdoptCloudVaultUseCase(
        FakeCryptoManagerPort(),
        FakeVaultMetadataPort(),
        FakeCleanupRepository(),
        com.browntowndev.enclave.core.testing
            .FakeBiometricPort(),
        FakeCloudSyncPort(),
    ) {
    val calls =
        mutableListOf<com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome.MismatchRequiresClobber>()
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(
        payload: com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome.MismatchRequiresClobber,
    ): Result<Unit> {
        calls += payload
        events?.add("adopt")
        return result
    }
}

/** Recording [BootstrapCloudVaultFromLocalUseCase] fake (ENC-28), mirroring the app migration's. */
class FakeBootstrapCloudVaultFromLocalUseCase(
    private val events: MutableList<String>? = null,
) : BootstrapCloudVaultFromLocalUseCase(FakeVaultMetadataPort(), FakeCloudSyncPort()) {
    var callCount = 0
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(): Result<Unit> {
        callCount++
        events?.add("bootstrap")
        return result
    }
}

/** Recording [StartCloudSyncListeningUseCase] fake (ENC-28), mirroring the app migration's. */
class FakeStartCloudSyncListeningUseCase(
    private val events: MutableList<String>? = null,
) : StartCloudSyncListeningUseCase(
        FakeCloudSyncPort(),
        com.browntowndev.enclave.core.testing
            .FakeEntitlementPort(),
    ) {
    val calls = mutableListOf<Boolean>()
    var result: StartCloudSyncResult = StartCloudSyncResult.Started

    override suspend fun invoke(
        uploadLocalFirst: Boolean,
        onProgress: (suspend (com.browntowndev.enclave.domain.model.sync.CloudSyncReplayProgress) -> Unit)?,
    ): StartCloudSyncResult {
        calls += uploadLocalFirst
        events?.add("startSync")
        return result
    }
}

class FakeStartInitialSyncUseCase(
    private val events: MutableList<String>? = null,
) : com.browntowndev.enclave.application.usecase.security.StartInitialSyncUseCase(
        com.browntowndev.enclave.core.testing
            .FakeSyncOrchestrator(),
        com.browntowndev.enclave.core.testing
            .FakeEntitlementPort(),
        com.browntowndev.enclave.core.testing
            .FakeEmbeddingRegenerationEnqueuePort(),
    ) {
    val calls = mutableListOf<Boolean>()
    var retryCount = 0
    var result: StartCloudSyncResult = StartCloudSyncResult.Started

    override suspend fun invoke(uploadLocalFirst: Boolean): StartCloudSyncResult {
        calls += uploadLocalFirst
        events?.add("startSync")
        return result
    }

    override suspend fun retrySyncAndIndexing() {
        retryCount++
    }
}

/** Recording [DeleteAllChatsUseCase] fake (ENC-28). */
class FakeDeleteAllChatsUseCase : DeleteAllChatsUseCase(FakeChatPort()) {
    var callCount = 0

    /** When set, invoke throws this after recording the call. */
    var failure: Throwable? = null

    override suspend fun invoke() {
        callCount++
        failure?.let { throw it }
    }
}

/** Recording [DeleteAllMediaUseCase] fake (ENC-28). */
class FakeDeleteAllMediaUseCase : DeleteAllMediaUseCase(FakeStudioPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [DeleteAllMemoriesUseCase] fake (ENC-28). */
class FakeDeleteAllMemoriesUseCase : DeleteAllMemoriesUseCase(FakeMemoriesPort()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [DeleteAllArtifactsUseCase] fake (ENC-28). */
class FakeDeleteAllArtifactsUseCase : DeleteAllArtifactsUseCase(FakeCleanupRepository()) {
    var callCount = 0

    override suspend fun invoke() {
        callCount++
    }
}

/** Recording [DeleteAccountUseCase] fake (ENC-28). */
class FakeDeleteAccountUseCase :
    DeleteAccountUseCase(
        FakeCloudSyncPort(),
        FakeAuthManager(),
        FakeCleanupRepository(),
        FakeCryptoManagerPort(),
        com.browntowndev.enclave.core.testing
            .FakeBiometricPort(),
        FakeVaultMetadataPort(),
        com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase(
            com.browntowndev.enclave.application.usecase.modelconfig
                .GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
            com.browntowndev.enclave.application.usecase.byok
                .GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
            FakeSetDefaultModelUseCase(),
            com.browntowndev.enclave.application.usecase.byok
                .GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
            GetTtsProvidersUseCase(FakeTtsProviderPort()),
            GetMediaProvidersUseCase(FakeMediaProviderPort()),
            FakeLocalImageGenerationCapability(),
            com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase(
                com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort(),
            com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort(),
            ),
        ),
        EnabledModelsGuard(FakeEnabledModelsPort()),
        com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort(),
        ByokEnabledModelsGuard(FakeByokEnabledModelsPort()),
        LocalEnabledModelsGuard(FakeLocalEnabledModelsPort()),
    ) {
    var callCount = 0
    var result: Result<Unit> = Result.success(Unit)

    /** When set, invoke throws this after recording the call. */
    var failure: Throwable? = null

    override suspend fun invoke(): Result<Unit> {
        callCount++
        failure?.let { throw it }
        return result
    }
}

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases] bundle (ENC-28). */
class FakeSettingsPreferencesUseCases(
    override val getSettings: FakeGetSettingsUseCase = FakeGetSettingsUseCase(),
    override val updateTheme: FakeUpdateThemeUseCase = FakeUpdateThemeUseCase(),
    override val updateHapticResponse: FakeUpdateHapticResponseUseCase = FakeUpdateHapticResponseUseCase(),
    override val updateCustomizationEnabled: FakeUpdateCustomizationEnabledUseCase = FakeUpdateCustomizationEnabledUseCase(),
    override val updateSelectedPromptOption: FakeUpdateSelectedPromptOptionUseCase = FakeUpdateSelectedPromptOptionUseCase(),
    override val updateCustomPromptText: FakeUpdateCustomPromptTextUseCase = FakeUpdateCustomPromptTextUseCase(),
    override val updateAllowMemories: FakeUpdateAllowMemoriesUseCase = FakeUpdateAllowMemoriesUseCase(),
    override val updateSearchEnabled: FakeUpdateSearchEnabledUseCase = FakeUpdateSearchEnabledUseCase(),
    override val updateSearchProvider: FakeUpdateSearchProviderUseCase = FakeUpdateSearchProviderUseCase(),
    override val saveTavilyApiKey: FakeSaveTavilyApiKeyUseCase = FakeSaveTavilyApiKeyUseCase(),
    override val clearTavilyApiKey: FakeClearTavilyApiKeyUseCase = FakeClearTavilyApiKeyUseCase(),
    override val saveExaApiKey: FakeSaveExaApiKeyUseCase = FakeSaveExaApiKeyUseCase(),
    override val clearExaApiKey: FakeClearExaApiKeyUseCase = FakeClearExaApiKeyUseCase(),
    override val updateXSearchEnabled: FakeUpdateXSearchEnabledUseCase = FakeUpdateXSearchEnabledUseCase(),
    override val saveXApiKey: FakeSaveXApiKeyUseCase = FakeSaveXApiKeyUseCase(),
    override val clearXApiKey: FakeClearXApiKeyUseCase = FakeClearXApiKeyUseCase(),
    override val updateShowSearchProviderSwitchAlert: FakeUpdateShowSearchProviderSwitchAlertUseCase =
        FakeUpdateShowSearchProviderSwitchAlertUseCase(),
    override val updateBackgroundInferenceEnabled: FakeUpdateBackgroundInferenceEnabledUseCase =
        FakeUpdateBackgroundInferenceEnabledUseCase(),
    override val updateAutomaticErrorTrackingEnabled: FakeUpdateAutomaticErrorTrackingEnabledUseCase =
        FakeUpdateAutomaticErrorTrackingEnabledUseCase(),
    override val saveCacMcpPassword: FakeSaveCacMcpPasswordUseCase = FakeSaveCacMcpPasswordUseCase(),
    override val clearCacMcpPassword: FakeClearCacMcpPasswordUseCase = FakeClearCacMcpPasswordUseCase(),
    override val saveCacConfig: FakeSaveCacConfigUseCase = FakeSaveCacConfigUseCase(),
    override val clearCacConfig: FakeClearCacConfigUseCase = FakeClearCacConfigUseCase(),
    override val updateTranscriptionMode: FakeUpdateTranscriptionModeUseCase = FakeUpdateTranscriptionModeUseCase(),
    override val updateDictationStyle: FakeUpdateDictationStyleUseCase = FakeUpdateDictationStyleUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases] bundle (ENC-28). */
class FakeSettingsLocalModelUseCases(
    override val getLocalModelAssets: FakeGetLocalModelAssetsUseCase = FakeGetLocalModelAssetsUseCase(),
    override val getRestorableLocalModels: FakeGetRestorableLocalModelsUseCase = FakeGetRestorableLocalModelsUseCase(),
    override val saveLocalModelPreset: FakeSaveLocalModelPresetUseCase = FakeSaveLocalModelPresetUseCase(),
    override val reDownloadModel: FakeReDownloadModelUseCase = FakeReDownloadModelUseCase(),
    override val getModelPacksForSettings: FakeGetModelPacksForSettingsUseCase = FakeGetModelPacksForSettingsUseCase(),
    override val getLocalModelPresenceForSettings: FakeGetLocalModelPresenceForSettingsUseCase =
        FakeGetLocalModelPresenceForSettingsUseCase(),
    override val observeActiveUtilityModels: FakeObserveActiveUtilityModelsUseCase = FakeObserveActiveUtilityModelsUseCase(),
    override val reDownloadModelPack: FakeReDownloadModelPackUseCase = FakeReDownloadModelPackUseCase(),
    override val deleteModelPack: FakeDeleteModelPackUseCase = FakeDeleteModelPackUseCase(),
    override val observeOptionalPackDecisions: FakeObserveOptionalPackDecisionsUseCase = FakeObserveOptionalPackDecisionsUseCase(),
    override val observeFailedDownloadShas: FakeObserveFailedDownloadShasUseCase = FakeObserveFailedDownloadShasUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases] bundle (ENC-28). */
class FakeSettingsApiProviderUseCases(
    override val getApiModelAssets: FakeGetApiModelAssetsUseCase = FakeGetApiModelAssetsUseCase(),
    override val saveApiProviderDraft: FakeSaveApiProviderDraftUseCase = FakeSaveApiProviderDraftUseCase(),
    override val saveApiPreset: FakeSaveApiPresetUseCase = FakeSaveApiPresetUseCase(),
    override val discoverApiModels: FakeDiscoverApiModelsUseCase = FakeDiscoverApiModelsUseCase(),
    override val applyApiModelMetadataDefaults: ApplyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
    override val testApiProviderConnection: FakeTestApiProviderConnectionUseCase = FakeTestApiProviderConnectionUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases

internal data class EnabledModelsTestPair(
    val observeEnabledModels: ObserveEnabledModelsUseCase,
    val setModelEnabled: SetModelEnabledUseCase,
    val observeByokEnabledModels: ObserveByokEnabledModelsUseCase,
    val setByokModelEnabled: SetByokModelEnabledUseCase,
    val observeLocalEnabledModels: ObserveLocalEnabledModelsUseCase,
    val setLocalModelEnabled: SetLocalModelEnabledUseCase,
    val observeProvidedMediaEnabledModels: ObserveProvidedMediaEnabledModelsUseCase,
    val setProvidedMediaModelEnabled: SetProvidedMediaModelEnabledUseCase,
    val observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
)

internal fun enabledModelsTestPair(
    enabledModelsPort: FakeEnabledModelsPort,
    defaultModelPort: FakeDefaultModelPort = FakeDefaultModelPort(),
    byokEnabledModelsPort: FakeByokEnabledModelsPort = FakeByokEnabledModelsPort(),
    localEnabledModelsPort: FakeLocalEnabledModelsPort = FakeLocalEnabledModelsPort(),
    providedMediaEnabledModelsPort: FakeProvidedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(),
    providedMediaCatalogPort: FakeApiModelCatalogPort = FakeApiModelCatalogPort(),
    apiModelPort: FakeApiModelPort = FakeApiModelPort(),
    localModelPort: FakeLocalModelPort = FakeLocalModelPort(),
): EnabledModelsTestPair =
    EnabledModelsTestPair(
        observeEnabledModels = ObserveEnabledModelsUseCase(enabledModelsPort),
        setModelEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledModelsPort), defaultModelPort),
        observeByokEnabledModels = ObserveByokEnabledModelsUseCase(byokEnabledModelsPort),
        setByokModelEnabled =
            SetByokModelEnabledUseCase(
                ByokEnabledModelsGuard(byokEnabledModelsPort),
                defaultModelPort,
                apiModelPort,
            ),
        observeLocalEnabledModels = ObserveLocalEnabledModelsUseCase(localEnabledModelsPort),
        observeProvidedMediaEnabledModels = ObserveProvidedMediaEnabledModelsUseCase(providedMediaEnabledModelsPort),
        setProvidedMediaModelEnabled = SetProvidedMediaModelEnabledUseCase(providedMediaEnabledModelsPort),
        observeProvidedMediaCatalog =
            ObserveProvidedMediaCatalogUseCase(
                providedMediaCatalogPort,
                com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                    com.browntowndev.enclave.core.testing.TestClock(),
                ),
            ),
        setLocalModelEnabled =
            SetLocalModelEnabledUseCase(
                LocalEnabledModelsGuard(localEnabledModelsPort),
                defaultModelPort,
                localModelPort,
            ),
    )


/** Six-row Provided roster fixture (ENC-1042): fake ids/names for tests only. */
internal fun fakeProvidedCatalogPort(): com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort {
    val roster =
        listOf(
            "google/gemini-3-flash-preview" to "Google: Gemini 3 Flash Preview",
            "google/gemini-3.1-pro-preview" to "Google: Gemini 3.1 Pro Preview",
            "anthropic/claude-sonnet-4.5" to "Anthropic: Claude Sonnet 4.5",
            "openai/gpt-5" to "OpenAI: GPT-5",
            "deepseek/deepseek-chat-v3.1" to "DeepSeek: DeepSeek V3.1",
            "x-ai/grok-4.20" to "SpaceXSI: Grok 4.20",
        ).map { (id, name) ->
            com.browntowndev.enclave.domain.model.config.ProvidedRosterModel(
                modelId = id,
                displayName = name,
                isMultimodal = id != "deepseek/deepseek-chat-v3.1",
                contextLength = 0,
                promptUsdPerMillion = 0.0,
                completionUsdPerMillion = 0.0,
                supportsReasoning = true,
            )
        }
    return com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort(
        initialRoster = roster,
        initialDefaultEnabledModelIds = roster.map { it.modelId }.toSet(),
    )
}

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases] bundle (ENC-28). */
class FakeSettingsAssignmentUseCases(
    override val getDefaultModels: FakeGetDefaultModelsUseCase = FakeGetDefaultModelsUseCase(),
    override val setDefaultModel: FakeSetDefaultModelUseCase = FakeSetDefaultModelUseCase(),
    override val clearDefaultModel: FakeClearDefaultModelUseCase = FakeClearDefaultModelUseCase(),
    override val resolveAssignedModelSelection: FakeResolveAssignedModelSelectionUseCase = FakeResolveAssignedModelSelectionUseCase(),
    enabledModelsPort: FakeEnabledModelsPort =
        FakeEnabledModelsPort(),
    defaultModelPort: FakeDefaultModelPort =
        FakeDefaultModelPort(),
    providedCatalogPort: com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort =
        fakeProvidedCatalogPort(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases {
    private val enabledModelsPair = enabledModelsTestPair(enabledModelsPort, defaultModelPort)

    override val observeEnabledModels: ObserveEnabledModelsUseCase =
        enabledModelsPair.observeEnabledModels

    override val setModelEnabled: SetModelEnabledUseCase =
        enabledModelsPair.setModelEnabled

    override val observeByokEnabledModels: ObserveByokEnabledModelsUseCase =
        enabledModelsPair.observeByokEnabledModels

    override val setByokModelEnabled: SetByokModelEnabledUseCase =
        enabledModelsPair.setByokModelEnabled

    override val observeLocalEnabledModels: ObserveLocalEnabledModelsUseCase =
        enabledModelsPair.observeLocalEnabledModels

    override val setLocalModelEnabled: SetLocalModelEnabledUseCase =
        enabledModelsPair.setLocalModelEnabled

    override val observeProvidedMediaEnabledModels: ObserveProvidedMediaEnabledModelsUseCase =
        enabledModelsPair.observeProvidedMediaEnabledModels

    override val setProvidedMediaModelEnabled: SetProvidedMediaModelEnabledUseCase =
        enabledModelsPair.setProvidedMediaModelEnabled

    override val observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase =
        enabledModelsPair.observeProvidedMediaCatalog

    override val observeProvidedRoster: com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase =
        com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase(providedCatalogPort, com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort())
}

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsDeletionUseCases] bundle (ENC-28). */
class FakeSettingsDeletionUseCases(
    override val prepareModelDeletion: FakePrepareModelDeletionUseCase = FakePrepareModelDeletionUseCase(),
    override val executeModelDeletionWithReassignment: FakeExecuteModelDeletionWithReassignmentUseCase =
        FakeExecuteModelDeletionWithReassignmentUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsDeletionUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases] bundle (ENC-28). */
class FakeSettingsTtsUseCases(
    override val getTtsProviders: FakeGetTtsProvidersUseCase = FakeGetTtsProvidersUseCase(),
    override val saveTtsProvider: FakeSaveTtsProviderUseCase = FakeSaveTtsProviderUseCase(),
    override val deleteTtsProvider: FakeDeleteTtsProviderUseCase = FakeDeleteTtsProviderUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases] bundle (ENC-28). */
class FakeSettingsLiveVoiceUseCases(
    override val getLiveVoiceProviders: FakeGetLiveVoiceProvidersUseCase = FakeGetLiveVoiceProvidersUseCase(),
    override val saveLiveVoiceProvider: FakeSaveLiveVoiceProviderUseCase = FakeSaveLiveVoiceProviderUseCase(),
    override val deleteLiveVoiceProvider: FakeDeleteLiveVoiceProviderUseCase = FakeDeleteLiveVoiceProviderUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases] bundle (ENC-28). */
class FakeSettingsMediaUseCases(
    override val getMediaProviders: FakeGetMediaProvidersUseCase = FakeGetMediaProvidersUseCase(),
    override val saveMediaProvider: FakeSaveMediaProviderUseCase = FakeSaveMediaProviderUseCase(),
    override val deleteMediaProvider: FakeDeleteMediaProviderUseCase = FakeDeleteMediaProviderUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases] bundle (ENC-28). */
class FakeSettingsAuthUseCases(
    override val loginWithGoogle: FakeLoginWithGoogleUseCase = FakeLoginWithGoogleUseCase(),
    override val logout: FakeLogoutUseCase = FakeLogoutUseCase(),
    override val getAuthState: FakeGetAuthStateUseCase = FakeGetAuthStateUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCases] over [FakeMemoriesPort] (ENC-28). */
class FakeSettingsMemoriesUseCases(
    val repository: FakeMemoriesPort = FakeMemoriesPort(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCases {
    override fun getAllMemoriesFlow(): Flow<List<com.browntowndev.enclave.domain.model.memory.Memory>> = repository.getAllMemoriesFlow()

    override suspend fun insertMemory(
        category: com.browntowndev.enclave.domain.model.memory.MemoryCategory,
        content: String,
    ): com.browntowndev.enclave.domain.model.memory.Memory = repository.insertMemory(category, content)

    override suspend fun updateMemory(
        id: String,
        content: String,
        category: com.browntowndev.enclave.domain.model.memory.MemoryCategory?,
    ) = repository.updateMemory(id, content, category)

    override suspend fun deleteMemory(id: String) = repository.deleteMemory(id)
}

/** Fake [com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCases] bundle (ENC-28). */
class FakeSettingsDataControlsUseCases(
    override val deleteAllChats: FakeDeleteAllChatsUseCase = FakeDeleteAllChatsUseCase(),
    override val deleteAllMedia: FakeDeleteAllMediaUseCase = FakeDeleteAllMediaUseCase(),
    override val deleteAllMemories: FakeDeleteAllMemoriesUseCase = FakeDeleteAllMemoriesUseCase(),
    override val deleteAllArtifacts: FakeDeleteAllArtifactsUseCase = FakeDeleteAllArtifactsUseCase(),
    override val deleteAccount: FakeDeleteAccountUseCase = FakeDeleteAccountUseCase(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCases

/** Fake umbrella [com.browntowndev.enclave.application.usecase.settings.SettingsUseCases] (ENC-28). */
class FakeSettingsUseCases(
    override val preferences: FakeSettingsPreferencesUseCases = FakeSettingsPreferencesUseCases(),
    override val localModels: FakeSettingsLocalModelUseCases = FakeSettingsLocalModelUseCases(),
    override val apiProviders: FakeSettingsApiProviderUseCases = FakeSettingsApiProviderUseCases(),
    override val assignments: FakeSettingsAssignmentUseCases = FakeSettingsAssignmentUseCases(),
    override val deletion: FakeSettingsDeletionUseCases = FakeSettingsDeletionUseCases(),
    override val tts: FakeSettingsTtsUseCases = FakeSettingsTtsUseCases(),
    override val liveVoice: FakeSettingsLiveVoiceUseCases = FakeSettingsLiveVoiceUseCases(),
    override val media: FakeSettingsMediaUseCases = FakeSettingsMediaUseCases(),
    override val auth: FakeSettingsAuthUseCases = FakeSettingsAuthUseCases(),
    override val memories: FakeSettingsMemoriesUseCases = FakeSettingsMemoriesUseCases(),
    override val dataControls: FakeSettingsDataControlsUseCases = FakeSettingsDataControlsUseCases(),
) : com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
