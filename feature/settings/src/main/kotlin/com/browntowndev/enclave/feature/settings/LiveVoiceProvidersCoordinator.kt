package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.LiveVoiceProviderDraft
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class LiveVoiceProvidersCoordinator
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val liveVoiceUseCases: SettingsLiveVoiceUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onShowLiveVoiceProvidersSheet(
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            show: Boolean,
        ) {
            liveVoiceState.update { it.copy(isSheetOpen = show) }
        }

        fun onFetchLiveVoiceModels(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) {
            val draft = liveVoiceState.value.assetDraft ?: liveVoiceState.value.selectedAsset ?: return
            val credentialAlias = resolveLiveVoiceCredentialAlias(liveVoiceState.value, draft)
            if (currentApiKey.value.isBlank() && credentialAlias == null) return

            liveVoiceState.update { it.copy(isDiscoveringApiModels = true) }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.liveVoice.models.fetch",
                    "Failed to fetch Live Voice provider models",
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
                                selectedModelId = draft.modelName?.takeIf(String::isNotBlank),
                            ),
                        )
                    liveVoiceState.update { state ->
                        state.copy(
                            discoveredApiModels = result.models.filterLiveVoiceModels(draft.provider.toDomain()),
                            discoveredApiModelScope = result.scope,
                            isDiscoveryTruncated = result.isTruncated,
                        )
                    }
                } finally {
                    liveVoiceState.update { it.copy(isDiscoveringApiModels = false) }
                }
            }
        }

        fun onStartCreateLiveVoiceProviderAsset(liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>) {
            liveVoiceState.update {
                it.copy(
                    selectedAsset = null,
                    assetDraft =
                        LiveVoiceProviderAssetUi(
                            provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.GOOGLE,
                        ),
                )
            }
        }

        fun onLiveVoiceAssetFieldChange(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: LiveVoiceProviderAssetUi,
        ) {
            val previousDraft = liveVoiceState.value.assetDraft ?: liveVoiceState.value.selectedAsset
            val discoveryScopeChanged =
                previousDraft?.provider != asset.provider ||
                    previousDraft.baseUrl != asset.baseUrl ||
                    previousDraft.credentialAlias != asset.credentialAlias

            liveVoiceState.update {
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
                        "settings.providers.liveVoice.default.update",
                        "Failed to update default Live Voice provider",
                        "Failed to update setting",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    if (asset.useAsDefault) {
                        assignmentsUseCases.setDefaultModel(
                            modelType = ModelType.LIVE_VOICE,
                            localConfigId = null,
                            apiConfigId = null,
                            liveVoiceProviderId = LiveVoiceProviderId(asset.id),
                        ).failureOrNull()?.let { throw it }
                    } else if (previousDraft?.useAsDefault == true) {
                        assignmentsUseCases.clearDefaultModel(ModelType.LIVE_VOICE)
                    }
                }
            }

            if (discoveryScopeChanged) {
                liveVoiceState.update { it.copy(discoveredApiModels = emptyList(), discoveredApiModelScope = null) }
                onFetchLiveVoiceModels(scope, liveVoiceState, currentApiKey)
            }
        }

        fun onSelectLiveVoiceProviderAsset(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: LiveVoiceProviderAssetUi?,
        ) {
            liveVoiceState.update {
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
                onFetchLiveVoiceModels(scope, liveVoiceState, currentApiKey)
            }
        }

        fun onSaveLiveVoiceProvider(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) {
            val draft = liveVoiceState.value.assetDraft ?: return
            val sourceCredentialAlias =
                if (currentApiKey.value.isBlank()) {
                    liveVoiceState.value.selectedReusableApiCredentialAlias
                } else {
                    null
                }

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.liveVoice.save",
                    "Failed to save Live Voice provider",
                    "Failed to save provider",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val liveVoiceId =
                    liveVoiceUseCases
                        .saveLiveVoiceProvider(
                            LiveVoiceProviderDraft(
                                id = LiveVoiceProviderId(draft.id),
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
                        modelType = ModelType.LIVE_VOICE,
                        localConfigId = null,
                        apiConfigId = null,
                        liveVoiceProviderId = liveVoiceId,
                    ).failureOrNull()?.let { throw it }
                }

                currentApiKey.value = ""
                liveVoiceState.update { LiveVoiceProvidersTransientState() }
                onSuccess()
            }
        }

        fun onDeleteLiveVoiceProviderAsset(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId,
            assignmentsUseCases: SettingsAssignmentUseCases,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.providers.liveVoice.delete",
                    "Failed to delete Live Voice provider",
                    "Failed to delete provider",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val defaults = assignmentsUseCases.getDefaultModels().first()
                val liveVoiceDefault = defaults.find { it.modelType == ModelType.LIVE_VOICE }
                if (liveVoiceDefault?.liveVoiceProviderId == id) {
                    // Clear the slot assignment before removing the provider so Firestore never
                    // retains a default_models FK pointing at a deleted live_voice_providers doc.
                    assignmentsUseCases.clearDefaultModel(ModelType.LIVE_VOICE)
                }
                liveVoiceUseCases.deleteLiveVoiceProvider(id)
            }
        }
    }
