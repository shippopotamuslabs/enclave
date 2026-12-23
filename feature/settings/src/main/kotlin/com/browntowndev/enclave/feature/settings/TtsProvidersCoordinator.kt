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
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

internal class TtsProvidersCoordinator
    @Inject
    constructor(
        apiProviderUseCases: SettingsApiProviderUseCases,
        private val ttsUseCases: SettingsTtsUseCases,
        errorHandler: ViewModelErrorHandler,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<TtsProviderAssetUi, TtsProviderId>(
                apiProviderUseCases,
                errorHandler,
                ProviderAssetOps<TtsProviderAssetUi, TtsProviderId>(
                    newDraft = { TtsProviderAssetUi(provider = ApiProviderUi.GOOGLE) },
                    selectedModelIdFor = { asset ->
                        asset.modelName?.takeIf(String::isNotBlank)?.takeIf { modelId ->
                            ApiProviderModelPolicy.isTtsModelCandidate(asset.provider.toDomain(), modelId, isAudioGenerationCapable = true)
                        }
                    },
                    filterModels = { models, provider, _ -> models.filterTtsModels(provider) },
                    setDefaultForId = { assignments, id, _ ->
                        assignments
                            .setDefaultModel(ModelType.TTS, DefaultModelTarget.Tts(id))
                            .failureOrNull()
                            ?.let { throw it }
                    },
                    clearDefault = { assignments, _ -> assignments.clearDefaultModel(ModelType.TTS) },
                    saveDraft = { asset, apiKey, sourceAlias ->
                        ttsUseCases
                            .saveTtsProvider(
                                TtsProviderDraft(
                                    id = TtsProviderId(asset.id),
                                    displayName = asset.displayName,
                                    provider = asset.provider.toDomain(),
                                    modelName = asset.modelName,
                                    voiceName = asset.voiceName,
                                    baseUrl = asset.baseUrl,
                                    credentialAlias = asset.credentialAlias,
                                    apiKey = apiKey,
                                    sourceCredentialAlias = sourceAlias,
                                ),
                            ).getOrNull() ?: throw IllegalStateException("Operation failed")
                    },
                    delete = { _, id -> ttsUseCases.deleteTtsProvider(id) },
                    labels =
                        ProviderAssetLabels(
                            fetch =
                                ProviderAssetLabel(
                                    "settings.providers.tts.models.fetch",
                                    "Failed to fetch TTS provider models",
                                    "Failed to fetch models",
                                ),
                            defaultUpdate =
                                ProviderAssetLabel(
                                    "settings.providers.tts.default.update",
                                    "Failed to update default TTS provider",
                                    "Failed to update setting",
                                ),
                            save =
                                ProviderAssetLabel(
                                    "settings.providers.tts.save",
                                    "Failed to save TTS provider",
                                    "Failed to save provider",
                                ),
                            delete =
                                ProviderAssetLabel(
                                    "settings.providers.tts.delete",
                                    "Failed to delete TTS provider",
                                    "Failed to delete provider",
                                ),
                        ),
                ),
            )

        fun onShowTtsProvidersSheet(
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            show: Boolean,
        ) = support.showSheet(ttsState, show)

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

        fun onDeleteTtsProviderAsset(
            scope: CoroutineScope,
            id: TtsProviderId,
        ) = support.delete(scope, id)
    }
