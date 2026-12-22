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
                            // Explicit PROVIDED branch (ENC-1148): same visible
                            // naming as API today, but never folded into it.
                            ModelSource.PROVIDED -> {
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

/**
 * Shown when an assignment exists but its stored configuration cannot be
 * decrypted. Presentation-owned copy (ENC-275), formerly the domain decrypt
 * exception's user message.
 */
private const val MODEL_SETTINGS_DECRYPT_MESSAGE =
    "Could not read your model settings. Unlock your vault with your password and try again."

internal fun DefaultModelAssignment.toUi(isMultimodal: Boolean = false): DefaultModelAssignmentUi =
    DefaultModelAssignmentUi(
        modelType = modelType.toUi(),
        source =
            when {
                source == ModelSource.PROVIDED -> ModelSourceUi.PROVIDED
                apiConfigId != null -> ModelSourceUi.API
                localConfigId != null -> ModelSourceUi.ON_DEVICE
                ttsProviderId != null -> ModelSourceUi.API // TTS is also API-based for now
                liveVoiceProviderId != null -> ModelSourceUi.API
                else -> ModelSourceUi.API
            },
        currentModelName =
            displayName
                ?: when {
                    source == ModelSource.PROVIDED ->
                        providedModelId?.takeIf { it.isNotBlank() } ?: modelId ?: "None Assigned"
                    localConfigId != null ||
                        apiConfigId != null ||
                        ttsProviderId != null ||
                        mediaProviderId != null ||
                        liveVoiceProviderId != null ->
                        MODEL_SETTINGS_DECRYPT_MESSAGE
                    else -> "None Assigned"
                },
        displayLabel = modelType.displayLabel,
        providerName = providerName,
        presetName =
            presetName
                ?: when {
                    source == ModelSource.PROVIDED ->
                        providedModelId?.takeIf { it.isNotBlank() } ?: modelId
                    localConfigId != null ||
                        apiConfigId != null ||
                        ttsProviderId != null ||
                        liveVoiceProviderId != null ->
                        MODEL_SETTINGS_DECRYPT_MESSAGE
                    else -> null
                },
        modelId = if (source == ModelSource.PROVIDED) providedModelId ?: modelId else modelId,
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

