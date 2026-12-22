package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

/**
 * Facade over BYOK, TTS, and media provider coordinators for [SettingsViewModel].
 */
@Suppress("TooManyFunctions")
internal class SettingsApiProvidersDelegate
    @Inject
    constructor(
        private val byokCoordinator: ByokProvidersCoordinator,
        private val ttsCoordinator: TtsProvidersCoordinator,
        private val liveVoiceCoordinator: LiveVoiceProvidersCoordinator,
        private val mediaCoordinator: MediaProvidersCoordinator,
    ) {
        constructor(
            byokCoordinator: ByokProvidersCoordinator,
            ttsCoordinator: TtsProvidersCoordinator,
            mediaCoordinator: MediaProvidersCoordinator,
        ) : this(
            byokCoordinator = byokCoordinator,
            ttsCoordinator = ttsCoordinator,
            liveVoiceCoordinator = defaultLiveVoiceProvidersCoordinator(),
            mediaCoordinator = mediaCoordinator,
        )

        fun onShowByokSheet(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            show: Boolean,
        ) = byokCoordinator.onShowByokSheet(apiState, show)

        fun onShowOpenRouterProvidersSheet(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            show: Boolean,
            modelId: String = "",
        ) = byokCoordinator.onShowOpenRouterProvidersSheet(
            scope = scope,
            apiState = apiState,
            show = show,
            modelId = modelId,
        )

        fun onShowTtsProvidersSheet(
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            show: Boolean,
        ) = ttsCoordinator.onShowTtsProvidersSheet(ttsState, show)

        fun onShowLiveVoiceProvidersSheet(
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            show: Boolean,
        ) = liveVoiceCoordinator.onShowLiveVoiceProvidersSheet(liveVoiceState, show)

        fun onShowMediaProvidersSheet(
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            show: Boolean,
        ) = mediaCoordinator.onShowMediaProvidersSheet(mediaState, show)

        fun onSelectApiProviderAsset(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi?,
        ) = byokCoordinator.onSelectApiProviderAsset(scope, apiState, currentApiKey, asset)

        fun onSelectApiAsset(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            domainAsset: com.browntowndev.enclave.domain.model.config.ApiModelAsset,
        ) = byokCoordinator.onSelectApiAsset(scope, apiState, currentApiKey, domainAsset)

        fun onApiProviderAssetDraftChange(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: ApiModelAssetUi,
        ) = byokCoordinator.onApiProviderAssetDraftChange(scope, apiState, currentApiKey, asset)

        fun onApiModelConfigFieldChange(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            config: ApiModelConfigUi,
        ) = byokCoordinator.onApiModelConfigFieldChange(apiState, config)

        fun onSelectApiModelConfig(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            config: ApiModelConfigUi?,
        ) = byokCoordinator.onSelectApiModelConfig(apiState, config)

        fun onFetchApiModels(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = byokCoordinator.onFetchApiModels(scope, apiState, currentApiKey)

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun onSaveApiCredentials(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
            onShowSnackbar: (String) -> Unit,
            isSignedIn: Boolean = false,
        ) = byokCoordinator.onSaveApiCredentials(scope, apiState, currentApiKey, onSuccess, onShowSnackbar, isSignedIn)

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun onDeleteVaultedApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiCredentialsId,
            vaultCredentialId: String,
            onShowSnackbar: (String) -> Unit,
            onSuccess: () -> Unit = {},
        ) = byokCoordinator.onDeleteVaultedApiModelAsset(
            scope,
            deletionState,
            id,
            vaultCredentialId,
            onShowSnackbar,
            onSuccess,
        )

        fun onFetchTtsModels(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = ttsCoordinator.onFetchTtsModels(scope, ttsState, currentApiKey)

        fun onFetchLiveVoiceModels(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = liveVoiceCoordinator.onFetchLiveVoiceModels(scope, liveVoiceState, currentApiKey)

        fun onStartCreateTtsProviderAsset(ttsState: MutableStateFlow<TtsProvidersTransientState>) =
            ttsCoordinator.onStartCreateTtsProviderAsset(ttsState)

        fun onStartCreateLiveVoiceProviderAsset(liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>) =
            liveVoiceCoordinator.onStartCreateLiveVoiceProviderAsset(liveVoiceState)

        fun onTtsAssetFieldChange(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: TtsProviderAssetUi,
        ) = ttsCoordinator.onTtsAssetFieldChange(scope, ttsState, currentApiKey, assignmentsUseCases, asset)

        fun onSelectTtsProviderAsset(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: TtsProviderAssetUi?,
        ) = ttsCoordinator.onSelectTtsProviderAsset(scope, ttsState, currentApiKey, asset)

        fun onLiveVoiceAssetFieldChange(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: LiveVoiceProviderAssetUi,
        ) = liveVoiceCoordinator.onLiveVoiceAssetFieldChange(scope, liveVoiceState, currentApiKey, assignmentsUseCases, asset)

        fun onSelectLiveVoiceProviderAsset(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: LiveVoiceProviderAssetUi?,
        ) = liveVoiceCoordinator.onSelectLiveVoiceProviderAsset(scope, liveVoiceState, currentApiKey, asset)

        fun onSaveTtsProvider(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = ttsCoordinator.onSaveTtsProvider(scope, ttsState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onSaveLiveVoiceProvider(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = liveVoiceCoordinator.onSaveLiveVoiceProvider(scope, liveVoiceState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onStartCreateMediaProviderAsset(mediaState: MutableStateFlow<MediaProvidersTransientState>) =
            mediaCoordinator.onStartCreateMediaProviderAsset(mediaState)

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        fun onMediaAssetFieldChange(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: MediaProviderAssetUi,
        ) = mediaCoordinator.onMediaAssetFieldChange(scope, mediaState, apiState, currentApiKey, assignmentsUseCases, asset)

        fun onFetchMediaModels(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = mediaCoordinator.onFetchMediaModels(scope, mediaState, currentApiKey)

        fun onSelectMediaProviderAsset(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: MediaProviderAssetUi?,
        ) = mediaCoordinator.onSelectMediaProviderAsset(scope, mediaState, apiState, currentApiKey, asset)

        fun onSaveMediaProvider(
            scope: CoroutineScope,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = mediaCoordinator.onSaveMediaProvider(scope, mediaState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onStartCreateApiModelAsset(apiState: MutableStateFlow<ApiProvidersTransientState>) =
            byokCoordinator.onStartCreateApiModelAsset(apiState)

        fun onDeleteApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) = byokCoordinator.onDeleteApiModelAsset(scope, deletionState, id, onSuccess)

        fun onDeleteApiModelConfig(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) = byokCoordinator.onDeleteApiModelConfig(scope, deletionState, id, onSuccess)

        fun onDeleteTtsProviderAsset(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.TtsProviderId,
        ) = ttsCoordinator.onDeleteTtsProviderAsset(scope, id)

        fun onDeleteLiveVoiceProviderAsset(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId,
            assignmentsUseCases: SettingsAssignmentUseCases,
        ) = liveVoiceCoordinator.onDeleteLiveVoiceProviderAsset(scope, id, assignmentsUseCases)

        fun onDeleteMediaProviderAsset(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.MediaProviderId,
        ) = mediaCoordinator.onDeleteMediaProviderAsset(scope, id)

        fun onSaveApiModelConfig(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            onSuccess: () -> Unit,
        ) = byokCoordinator.onSaveApiModelConfig(scope, apiState, onSuccess)

        fun onTestApiProviderConnection(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onShowSnackbar: (String) -> Unit,
        ) = byokCoordinator.onTestApiProviderConnection(scope, apiState, currentApiKey, onShowSnackbar)

        fun onApiKeyChange(
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            apiKey: String,
        ) = byokCoordinator.onApiKeyChanged(apiState, currentApiKey, apiKey)
    }
