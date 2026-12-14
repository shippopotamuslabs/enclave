package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases
import com.browntowndev.enclave.application.usecase.settings.TtsProviderDraft
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TtsProvidersCoordinator
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val ttsUseCases: SettingsTtsUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onShowTtsProvidersSheet(
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            show: Boolean,
        ) {
            ttsState.update { it.copy(isSheetOpen = show) }
        }

        fun onFetchTtsModels(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) {
            val draft = ttsState.value.assetDraft ?: ttsState.value.selectedAsset ?: return
            val credentialAlias = resolveTtsCredentialAlias(ttsState.value, draft)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return

            ttsState.update { it.copy(isDiscoveringApiModels = true) }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.tts.models.fetch",
                    "Failed to fetch TTS provider models",
                    "Failed to fetch models",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                try {
                    val result =
                        apiProviderUseCases.discoverApiModels(
                            ApiModelDiscoveryRequest(
                                provider = draft.provider.toDomain(),
                                currentApiKey = currentApiKey.value,
                                credentialAlias = credentialAlias,
                                baseUrl = draft.baseUrl,
                                selectedModelId =
                                    draft.modelName
                                        ?.takeIf(String::isNotBlank)
                                        ?.takeIf { modelId ->
                                            ApiProviderModelPolicy.isTtsModelCandidate(
                                                draft.provider.toDomain(),
                                                modelId,
                                                isAudioGenerationCapable = true,
                                            )
                                        },
                            ),
                        )
                    ttsState.update { state ->
                        state.copy(
                            discoveredApiModels = result.models.filterTtsModels(draft.provider.toDomain()),
                            discoveredApiModelScope = result.scope,
                            isDiscoveryTruncated = result.isTruncated,
                        )
                    }
                } finally {
                    ttsState.update { it.copy(isDiscoveringApiModels = false) }
                }
            }
        }

        fun onStartCreateTtsProviderAsset(ttsState: MutableStateFlow<TtsProvidersTransientState>) {
            ttsState.update {
                it.copy(
                    selectedAsset = null,
                    assetDraft = TtsProviderAssetUi(provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.GOOGLE),
                )
            }
        }

        fun onTtsAssetFieldChange(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: TtsProviderAssetUi,
        ) {
            val previousDraft = ttsState.value.assetDraft ?: ttsState.value.selectedAsset
            val discoveryScopeChanged =
                previousDraft?.provider != asset.provider ||
                    previousDraft.baseUrl != asset.baseUrl ||
                    previousDraft.credentialAlias != asset.credentialAlias

            ttsState.update {
                it.copy(
                    assetDraft = asset,
                    selectedReusableApiCredentialAlias =
                        if (it.assetDraft?.provider != asset.provider) {
                            null
                        } else {
                            it.selectedReusableApiCredentialAlias
                        },
                    selectedReusableApiCredentialName =
                        if (it.assetDraft?.provider != asset.provider) {
                            null
                        } else {
                            it.selectedReusableApiCredentialName
                        },
                )
            }

            if (asset.id.isNotBlank()) {
                scope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "settings.providers.tts.default.update",
                        "Failed to update default TTS provider",
                        "Failed to update setting",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    if (asset.useAsDefault) {
                        assignmentsUseCases.setDefaultModel(
                            modelType = ModelType.TTS,
                            localConfigId = null,
                            apiConfigId = null,
                            ttsProviderId = TtsProviderId(asset.id),
                        ).failureOrNull()?.let { throw it }
                    } else if (previousDraft?.useAsDefault == true) {
                        assignmentsUseCases.clearDefaultModel(ModelType.TTS)
                    }
                }
            }

            if (discoveryScopeChanged) {
                ttsState.update { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) }
                onFetchTtsModels(scope, ttsState, currentApiKey)
            }
        }

        fun onSelectTtsProviderAsset(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: TtsProviderAssetUi?,
        ) {
            ttsState.update {
                it.copy(
                    selectedAsset = asset,
                    assetDraft = asset,
                    selectedReusableApiCredentialAlias = null,
                    selectedReusableApiCredentialName = null,
                    discoveredApiModels = emptyList(),
                    discoveredApiModelScope = null,
                )
            }
            currentApiKey.value = ""
            if (asset != null) {
                onFetchTtsModels(scope, ttsState, currentApiKey)
            }
        }

        fun onSaveTtsProvider(
            scope: CoroutineScope,
            ttsState: MutableStateFlow<TtsProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) {
            val draft = ttsState.value.assetDraft ?: return
            val sourceCredentialAlias =
                if (currentApiKey.value.isBlank()) {
                    ttsState.value.selectedReusableApiCredentialAlias
                } else {
                    null
                }

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.tts.save",
                    "Failed to save TTS provider",
                    "Failed to save provider",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val ttsId =
                    ttsUseCases
                        .saveTtsProvider(
                            TtsProviderDraft(
                                id = TtsProviderId(draft.id),
                                displayName = draft.displayName,
                                provider = draft.provider.toDomain(),
                                modelName = draft.modelName,
                                voiceName = draft.voiceName,
                                baseUrl = draft.baseUrl,
                                credentialAlias = draft.credentialAlias,
                                apiKey = currentApiKey.value,
                                sourceCredentialAlias = sourceCredentialAlias,
                            ),
                        ).getOrNull() ?: throw IllegalStateException("Operation failed")

                if (draft.useAsDefault) {
                    assignmentsUseCases.setDefaultModel(
                        modelType = ModelType.TTS,
                        localConfigId = null,
                        apiConfigId = null,
                        ttsProviderId = ttsId,
                    ).failureOrNull()?.let { throw it }
                }

                currentApiKey.value = ""
                ttsState.update { TtsProvidersTransientState() }
                onSuccess()
            }
        }

        fun onDeleteTtsProviderAsset(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.TtsProviderId,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.tts.delete",
                    "Failed to delete TTS provider",
                    "Failed to delete provider",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                ttsUseCases.deleteTtsProvider(id)
            }
        }
    }
