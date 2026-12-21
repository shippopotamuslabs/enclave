package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

internal class TtsProvidersCoordinator
    @Inject
    constructor(
        apiProviderUseCases: SettingsApiProviderUseCases,
        private val ttsUseCases: SettingsTtsUseCases,
        errorHandler: ViewModelErrorHandler,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<TtsProvidersTransientState, TtsProviderAssetUi>(
                apiProviderUseCases, errorHandler, ProviderAssetOps<TtsProvidersTransientState, TtsProviderAssetUi>(
                    emptyState = { TtsProvidersTransientState() },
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
                    newDraft = { TtsProviderAssetUi(provider = ApiProviderUi.GOOGLE) },
                    resolveCredentialAlias = { state, asset -> resolveTtsCredentialAlias(state, asset) },
                    selectedModelIdFor = { asset ->
                        asset.modelName?.takeIf(String::isNotBlank)?.takeIf { modelId ->
                            ApiProviderModelPolicy.isTtsModelCandidate(asset.provider.toDomain(), modelId, isAudioGenerationCapable = true)
                        }
                    },
                    filterModels = { models, provider -> models.filterTtsModels(provider) },
                    assetId = { it.id },
                    assetProvider = { it.provider },
                    assetBaseUrl = { it.baseUrl },
                    assetCredentialAlias = { it.credentialAlias },
                    assetUseAsDefault = { it.useAsDefault },
                    setDefaultForId = { assignments, id ->
                        assignments.setDefaultModel(ModelType.TTS, null, null, ttsProviderId = TtsProviderId(id))
                            .failureOrNull()?.let { throw it }
                    },
                    clearDefault = { it.clearDefaultModel(ModelType.TTS) },
                    saveDraft = { asset, apiKey, sourceAlias ->
                        ttsUseCases.saveTtsProvider(
                            TtsProviderDraft(
                                id = TtsProviderId(asset.id), displayName = asset.displayName,
                                provider = asset.provider.toDomain(), modelName = asset.modelName,
                                voiceName = asset.voiceName, baseUrl = asset.baseUrl,
                                credentialAlias = asset.credentialAlias, apiKey = apiKey,
                                sourceCredentialAlias = sourceAlias,
                            ),
                        ).getOrNull()?.value ?: throw IllegalStateException("Operation failed")
                    },
                    deleteById = { _, id -> ttsUseCases.deleteTtsProvider(TtsProviderId(id)) },
                    labels =
                        ProviderAssetLabels(
                            fetch = ProviderAssetLabel("settings.providers.tts.models.fetch", "Failed to fetch TTS provider models",
                                "Failed to fetch models"),
                            defaultUpdate = ProviderAssetLabel("settings.providers.tts.default.update",
                                "Failed to update default TTS provider", "Failed to update setting"),
                            save = ProviderAssetLabel("settings.providers.tts.save", "Failed to save TTS provider",
                                "Failed to save provider"),
                            delete = ProviderAssetLabel("settings.providers.tts.delete", "Failed to delete TTS provider",
                                "Failed to delete provider"),
                        ),
                ),
            )
        fun onShowTtsProvidersSheet(ttsState: MutableStateFlow<TtsProvidersTransientState>, show: Boolean) =
            support.showSheet(ttsState, show)
        fun onFetchTtsModels(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = support.fetchModels(scope, ttsState, currentApiKey)
        fun onStartCreateTtsProviderAsset(ttsState: MutableStateFlow<TtsProvidersTransientState>) = support.startCreate(ttsState)
        fun onTtsAssetFieldChange(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: TtsProviderAssetUi,
        ) = support.fieldChange(scope, ttsState, currentApiKey, assignmentsUseCases, asset)
        fun onSelectTtsProviderAsset(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: TtsProviderAssetUi?,
        ) = support.select(scope, ttsState, currentApiKey, asset)
        fun onSaveTtsProvider(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = support.save(scope, ttsState, currentApiKey, assignmentsUseCases, onSuccess)
        fun onDeleteTtsProviderAsset(scope: CoroutineScope, id: TtsProviderId) = support.delete(scope, id.value)
    }
