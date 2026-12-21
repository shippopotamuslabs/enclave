package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.LiveVoiceProviderDraft
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

internal class LiveVoiceProvidersCoordinator
    @Inject
    constructor(
        apiProviderUseCases: SettingsApiProviderUseCases,
        private val liveVoiceUseCases: SettingsLiveVoiceUseCases,
        errorHandler: ViewModelErrorHandler,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<LiveVoiceProvidersTransientState, LiveVoiceProviderAssetUi>(
                apiProviderUseCases, errorHandler, ProviderAssetOps<LiveVoiceProvidersTransientState, LiveVoiceProviderAssetUi>(
                    emptyState = { LiveVoiceProvidersTransientState() },
                    withSheetOpen = { state, show -> state.copy(isSheetOpen = show) },
                    assetDraft = { it.assetDraft },
                    selectedAsset = { it.selectedAsset },
                    selectedReusableAlias = { it.selectedReusableApiCredentialAlias },
                    withCreatedDraft = { state, draft -> state.copy(selectedAsset = null, assetDraft = draft) },
                    withFieldChanged = { state, asset ->
                        val providerChanged = state.assetDraft?.provider != asset.provider
                        state.copy(
                            assetDraft = asset,
                            selectedReusableApiCredentialAlias = if (providerChanged) null else state.selectedReusableApiCredentialAlias,
                            selectedReusableApiCredentialName = if (providerChanged) null else state.selectedReusableApiCredentialName,
                        )
                    },
                    withSelected = { state, asset ->
                        state.copy(
                            selectedAsset = asset, assetDraft = asset,
                            selectedReusableApiCredentialAlias = null, selectedReusableApiCredentialName = null,
                            discoveredApiModels = emptyList(), discoveredApiModelScope = null,
                        )
                    },
                    withDiscovering = { state, flag -> state.copy(isDiscoveringApiModels = flag) },
                    withDiscoveryCleared = { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) },
                    withDiscovered = { state, models, scope, truncated ->
                        state.copy(discoveredApiModels = models, discoveredApiModelScope = scope, isDiscoveryTruncated = truncated)
                    },
                    newDraft = { LiveVoiceProviderAssetUi(provider = ApiProviderUi.GOOGLE) },
                    resolveCredentialAlias = { state, asset -> resolveLiveVoiceCredentialAlias(state, asset) },
                    // LiveVoice passes any non-blank selected model through without TTS candidate gating.
                    selectedModelIdFor = { asset -> asset.modelName?.takeIf(String::isNotBlank) },
                    filterModels = { models, provider -> models.filterLiveVoiceModels(provider) },
                    assetId = { it.id },
                    assetProvider = { it.provider },
                    assetBaseUrl = { it.baseUrl },
                    assetCredentialAlias = { it.credentialAlias },
                    assetUseAsDefault = { it.useAsDefault },
                    setDefaultForId = { assignments, id ->
                        assignments.setDefaultModel(ModelType.LIVE_VOICE, null, null, liveVoiceProviderId = LiveVoiceProviderId(id))
                            .failureOrNull()?.let { throw it }
                    },
                    clearDefault = { it.clearDefaultModel(ModelType.LIVE_VOICE) },
                    saveDraft = { asset, apiKey, sourceAlias ->
                        liveVoiceUseCases.saveLiveVoiceProvider(
                            LiveVoiceProviderDraft(
                                id = LiveVoiceProviderId(asset.id), displayName = asset.displayName,
                                provider = asset.provider.toDomain(), modelName = asset.modelName,
                                voiceName = asset.voiceName, baseUrl = asset.baseUrl,
                                credentialAlias = asset.credentialAlias, apiKey = apiKey,
                                sourceCredentialAlias = sourceAlias,
                            ),
                        ).getOrNull()?.value ?: throw IllegalStateException("Operation failed")
                    },
                    deleteById = { assignments, id ->
                        val assignmentUseCases = requireNotNull(assignments) { "Assignment use cases are required" }
                        val defaults = assignmentUseCases.getDefaultModels().first()
                        val liveVoiceDefault = defaults.find { it.modelType == ModelType.LIVE_VOICE }
                        if (liveVoiceDefault?.liveVoiceProviderId == LiveVoiceProviderId(id)) {
                            // Clear the slot assignment before removing the provider so Firestore never
                            // retains a default_models FK pointing at a deleted live_voice_providers doc.
                            assignmentUseCases.clearDefaultModel(ModelType.LIVE_VOICE)
                        }
                        liveVoiceUseCases.deleteLiveVoiceProvider(LiveVoiceProviderId(id))
                    },
                    labels =
                        ProviderAssetLabels(
                            fetch = ProviderAssetLabel(
                                "settings.providers.liveVoice.models.fetch", "Failed to fetch Live Voice provider models",
                                "Failed to fetch models"),
                            defaultUpdate = ProviderAssetLabel("settings.providers.liveVoice.default.update",
                                "Failed to update default Live Voice provider", "Failed to update setting"),
                            save = ProviderAssetLabel("settings.providers.liveVoice.save", "Failed to save Live Voice provider",
                                "Failed to save provider"),
                            delete = ProviderAssetLabel("settings.providers.liveVoice.delete", "Failed to delete Live Voice provider",
                                "Failed to delete provider"),
                        ),
                ),
            )
        fun onShowLiveVoiceProvidersSheet(liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>, show: Boolean) =
            support.showSheet(liveVoiceState, show)
        fun onFetchLiveVoiceModels(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = support.fetchModels(scope, liveVoiceState, currentApiKey)
        fun onStartCreateLiveVoiceProviderAsset(liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>) =
            support.startCreate(liveVoiceState)
        fun onLiveVoiceAssetFieldChange(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: LiveVoiceProviderAssetUi,
        ) = support.fieldChange(scope, liveVoiceState, currentApiKey, assignmentsUseCases, asset)
        fun onSelectLiveVoiceProviderAsset(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: LiveVoiceProviderAssetUi?,
        ) = support.select(scope, liveVoiceState, currentApiKey, asset)
        fun onSaveLiveVoiceProvider(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = support.save(scope, liveVoiceState, currentApiKey, assignmentsUseCases, onSuccess)
        fun onDeleteLiveVoiceProviderAsset(
            scope: CoroutineScope,
            id: LiveVoiceProviderId,
            assignmentsUseCases: SettingsAssignmentUseCases,
        ) = support.delete(scope, id.value, assignmentsUseCases)
    }
