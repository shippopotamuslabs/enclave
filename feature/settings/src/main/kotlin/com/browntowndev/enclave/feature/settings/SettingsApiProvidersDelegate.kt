package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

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
            currentApiKey: String = "",
            credentialAlias: String? = null,
            baseUrl: String? = null,
            onShowSnackbar: (String) -> Unit = {},
        ) = byokCoordinator.onShowOpenRouterProvidersSheet(
            scope = scope,
            apiState = apiState,
            show = show,
            modelId = modelId,
            currentApiKey = currentApiKey,
            credentialAlias = credentialAlias,
            baseUrl = baseUrl,
            onShowSnackbar = onShowSnackbar,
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
            tag: String,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = byokCoordinator.onFetchApiModels(scope, tag, apiState, currentApiKey)

        fun onSaveApiCredentials(
            scope: CoroutineScope,
            tag: String,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            onSuccess: (ApiModelAssetUi, ApiModelConfigUi?) -> Unit,
            onShowSnackbar: (String) -> Unit,
        ) = byokCoordinator.onSaveApiCredentials(scope, tag, apiState, currentApiKey, onSuccess, onShowSnackbar)

        fun onFetchTtsModels(
            scope: CoroutineScope,
            tag: String,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = ttsCoordinator.onFetchTtsModels(scope, tag, ttsState, currentApiKey)

        fun onFetchLiveVoiceModels(
            scope: CoroutineScope,
            tag: String,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = liveVoiceCoordinator.onFetchLiveVoiceModels(scope, tag, liveVoiceState, currentApiKey)

        fun onStartCreateTtsProviderAsset(ttsState: MutableStateFlow<TtsProvidersTransientState>) =
            ttsCoordinator.onStartCreateTtsProviderAsset(ttsState)

        fun onStartCreateLiveVoiceProviderAsset(
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
        ) = liveVoiceCoordinator.onStartCreateLiveVoiceProviderAsset(liveVoiceState)

        fun onTtsAssetFieldChange(
            scope: CoroutineScope,
            tag: String,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: TtsProviderAssetUi,
        ) = ttsCoordinator.onTtsAssetFieldChange(scope, tag, ttsState, currentApiKey, assignmentsUseCases, asset)

        fun onSelectTtsProviderAsset(
            scope: CoroutineScope,
            tag: String,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: TtsProviderAssetUi?,
        ) = ttsCoordinator.onSelectTtsProviderAsset(scope, tag, ttsState, currentApiKey, asset)

        fun onLiveVoiceAssetFieldChange(
            scope: CoroutineScope,
            tag: String,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: LiveVoiceProviderAssetUi,
        ) = liveVoiceCoordinator.onLiveVoiceAssetFieldChange(scope, tag, liveVoiceState, currentApiKey, assignmentsUseCases, asset)

        fun onSelectLiveVoiceProviderAsset(
            scope: CoroutineScope,
            tag: String,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: LiveVoiceProviderAssetUi?,
        ) = liveVoiceCoordinator.onSelectLiveVoiceProviderAsset(scope, tag, liveVoiceState, currentApiKey, asset)

        fun onSaveTtsProvider(
            scope: CoroutineScope,
            tag: String,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = ttsCoordinator.onSaveTtsProvider(scope, tag, ttsState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onSaveLiveVoiceProvider(
            scope: CoroutineScope,
            tag: String,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = liveVoiceCoordinator.onSaveLiveVoiceProvider(scope, tag, liveVoiceState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onStartCreateMediaProviderAsset(mediaState: MutableStateFlow<MediaProvidersTransientState>) =
            mediaCoordinator.onStartCreateMediaProviderAsset(mediaState)

        fun onMediaAssetFieldChange(
            scope: CoroutineScope,
            tag: String,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: MediaProviderAssetUi,
        ) = mediaCoordinator.onMediaAssetFieldChange(scope, tag, mediaState, apiState, currentApiKey, assignmentsUseCases, asset)

        fun onFetchMediaModels(
            scope: CoroutineScope,
            tag: String,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = mediaCoordinator.onFetchMediaModels(scope, tag, mediaState, currentApiKey)

        fun onSelectMediaProviderAsset(
            scope: CoroutineScope,
            tag: String,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: MediaProviderAssetUi?,
        ) = mediaCoordinator.onSelectMediaProviderAsset(scope, tag, mediaState, apiState, currentApiKey, asset)

        fun onSaveMediaProvider(
            scope: CoroutineScope,
            tag: String,
            mediaState: MutableStateFlow<MediaProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = mediaCoordinator.onSaveMediaProvider(scope, tag, mediaState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onStartCreateApiModelAsset(apiState: MutableStateFlow<ApiProvidersTransientState>) =
            byokCoordinator.onStartCreateApiModelAsset(apiState)

        fun onDeleteApiModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            tag: String,
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) = byokCoordinator.onDeleteApiModelAsset(scope, deletionState, tag, id, onSuccess)

        fun onDeleteApiModelConfig(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            tag: String,
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) = byokCoordinator.onDeleteApiModelConfig(scope, deletionState, tag, id, onSuccess)

        fun onDeleteTtsProviderAsset(
            scope: CoroutineScope,
            tag: String,
            id: com.browntowndev.enclave.domain.model.config.TtsProviderId,
        ) = ttsCoordinator.onDeleteTtsProviderAsset(scope, tag, id)

        fun onDeleteLiveVoiceProviderAsset(
            scope: CoroutineScope,
            tag: String,
            id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId,
            assignmentsUseCases: SettingsAssignmentUseCases,
        ) = liveVoiceCoordinator.onDeleteLiveVoiceProviderAsset(scope, tag, id, assignmentsUseCases)

        fun onDeleteMediaProviderAsset(
            scope: CoroutineScope,
            tag: String,
            id: com.browntowndev.enclave.domain.model.config.MediaProviderId,
        ) = mediaCoordinator.onDeleteMediaProviderAsset(scope, tag, id)

        fun onSaveApiModelConfig(
            scope: CoroutineScope,
            tag: String,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            onSuccess: () -> Unit,
        ) = byokCoordinator.onSaveApiModelConfig(scope, tag, apiState, onSuccess)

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
