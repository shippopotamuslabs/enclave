package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ReassignmentCandidate
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import javax.inject.Inject

class ApiDiscoveryUiFilter
    @Inject
    constructor() {
        fun filter(
            models: List<DiscoveredApiModelUi>,
            query: String,
            providerFilters: Set<String>,
            sortOption: ModelSortOption,
            requireChatCapability: Boolean = false,
        ): List<DiscoveredApiModelUi> =
            filterDiscoveredModels(
                models = models,
                discovery =
                    ApiModelDiscoveryUiState(
                        searchQuery = query,
                        providerFilters = providerFilters,
                        sortOption = sortOption,
                    ),
                requireChatCapability = requireChatCapability,
            )
    }

class ReassignmentOptionUiMapper
    @Inject
    constructor() {
        fun map(candidates: List<ReassignmentCandidate>): List<ReassignmentOptionUi> =
            candidates.map { candidate ->
                ReassignmentOptionUi(
                    configId = candidate.configId?.value,
                    mediaProviderId = candidate.mediaProviderId?.value,
                    displayName =
                        when (candidate.source) {
                            ModelSource.ON_DEVICE -> candidate.configDisplayName.ifBlank { candidate.assetDisplayName }
                            ModelSource.API -> {
                                if (candidate.assetDisplayName == candidate.configDisplayName) {
                                    candidate.assetDisplayName
                                } else {
                                    "${candidate.assetDisplayName} - ${candidate.configDisplayName}"
                                }
                            }
                        },
                    source = candidate.source.toUi(),
                    providerName = candidate.providerName,
                    apiCredentialsId = candidate.apiCredentialsId?.value,
                    localModelId = candidate.localModelId?.value,
                )
            }
    }

internal fun DefaultModelAssignment.toUi(isMultimodal: Boolean = false): DefaultModelAssignmentUi =
    DefaultModelAssignmentUi(
        modelType = modelType.toUi(),
        source =
            when {
                apiConfigId != null -> ModelSourceUi.API
                localConfigId != null -> ModelSourceUi.ON_DEVICE
                ttsProviderId != null -> ModelSourceUi.API // TTS is also API-based for now
                liveVoiceProviderId != null -> ModelSourceUi.API
                else -> ModelSourceUi.API
            },
        currentModelName =
            displayName
                ?: when {
                    localConfigId != null ||
                        apiConfigId != null ||
                        ttsProviderId != null ||
                        mediaProviderId != null ||
                        liveVoiceProviderId != null ->
                        ActiveModelConfigurationDecryptException.USER_MESSAGE
                    else -> "None Assigned"
                },
        displayLabel = modelType.displayLabel,
        providerName = providerName,
        presetName =
            presetName
                ?: when {
                    localConfigId != null ||
                        apiConfigId != null ||
                        ttsProviderId != null ||
                        liveVoiceProviderId != null ->
                        ActiveModelConfigurationDecryptException.USER_MESSAGE
                    else -> null
                },
        modelId = modelId,
        isMultimodal = isMultimodal,
    )

internal fun blankApiModelAssetDraft(): ApiModelAssetUi =
    ApiModelAssetUi(
        credentialsId = "",
        displayName = "",
        provider = com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi.ANTHROPIC,
        baseUrl =
            com.browntowndev.enclave.domain.model.inference.ApiProvider.ANTHROPIC
                .defaultBaseUrl(),
        credentialAlias = "",
        configurations = emptyList(),
    )

internal fun blankApiPresetDraft(openRouterRouting: OpenRouterRoutingConfiguration = OpenRouterRoutingConfiguration()): ApiModelConfigUi =
    ApiModelConfigUi(openRouterRouting = openRouterRouting.toAssignmentUi())

