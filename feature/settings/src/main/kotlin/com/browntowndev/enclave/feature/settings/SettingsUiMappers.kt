package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ReassignmentCandidate
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toUi as sharedProvidedToUi
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.DiscoveredApiModelUi
import com.browntowndev.enclave.core.ui.component.byok.ModelSortOption
import com.browntowndev.enclave.core.ui.component.byok.filterDiscoveredModels
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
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

/** Source label for Provided assignments (ENC-1154), distinct from BYOK API rows. User-facing copy reads Enclave Cloud (ENC-639). */
internal const val PROVIDED_PROVIDER_LABEL = "Enclave Cloud"

/**
 * Provided catalog candidates for an assignment slot (ENC-1154 F4/F6):
 * Provided-eligible chat slots only (single domain definition), and only
 * when signed in — Provided inference needs an account token, so the
 * never-sign-in local-only path never sees the tab. Computed in the
 * ViewModel state path (assembler), not in composition.
 *
 * Candidates follow the same effective-enabled rule as the Enabled Models
 * tab ([EnabledModelsState.effectiveEnabledIds] against the catalog ids),
 * which mirrors the assignment guard ([EnabledModelsState.admitsAssignment]):
 * an unseeded store offers the full catalog; a seeded store offers only
 * enabled ids. The guard has no already-assigned exception — it rejects
 * assigning a disabled model even to the slot that already holds it — so
 * a disabled current assignment is not offered either; the user moves
 * away by picking another model.
 */
internal fun selectableProvidedAssetsForSlot(
    modelType: com.browntowndev.enclave.domain.model.inference.ModelType,
    isSignedIn: Boolean,
    enabledModelsState: EnabledModelsState = EnabledModelsState(),
    catalog: List<ProvidedRosterModel>,
    defaultEnabledIds: Set<String> = emptySet(),
): List<ProvidedModelAssetUi> =
    if (isSignedIn && modelType.isProvidedEligible) {
        val effectiveIds = enabledModelsState.effectiveEnabledIds(defaultEnabledIds)
        catalog
            .filter { it.modelId in effectiveIds }
            .map { it.toUi() }
    } else {
        emptyList()
    }

/**
 * Provided TTS picker entry (ENC-1158): the synthetic Provided asset,
 * offered only when signed in — the same signed-in gate as the
 * Provided chat picker, because Provided TTS authenticates with the
 * account token. Signed-out users get null (no cloud entry; local and
 * BYOK assignment untouched). [isDefault] is true only when the
 * persisted TTS assignment already points at the Provided asset, so a
 * BYOK/local default is never displaced.
 */
internal fun providedTtsAssetUi(
    ttsProviderAssetUiMapper: TtsProviderAssetUiMapper,
    isSignedIn: Boolean,
    isDefault: Boolean,
): com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi? =
    if (isSignedIn) {
        ttsProviderAssetUiMapper.map(
            asset = com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset.asset,
            isDefault = isDefault,
        )
    } else {
        null
    }

internal fun ProvidedRosterModel.toUi(): ProvidedModelAssetUi = sharedProvidedToUi()

private fun DefaultModelAssignment.providedLabel(
    providedRoster: List<ProvidedRosterModel>,
): String? =
    if (com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
            .isProvidedTts(ttsProviderId)
    ) {
        // ENC-1158: the synthetic Provided TTS asset has no repository
        // row to resolve a display name from.
        com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset.DISPLAY_NAME
    } else if (source != ModelSource.PROVIDED) {
        null
    } else {
        providedRoster.firstOrNull { it.modelId == providedModelId }?.displayName
            ?: providedModelId?.takeIf { it.isNotBlank() }
            ?: modelId
    }

private val DefaultModelAssignment.hasConfigTarget: Boolean
    get() =
        localConfigId != null ||
            apiConfigId != null ||
            ttsProviderId != null ||
            mediaProviderId != null ||
            liveVoiceProviderId != null

internal fun DefaultModelAssignment.toUi(
    isMultimodal: Boolean = false,
    providedRoster: List<ProvidedRosterModel> = emptyList(),
): DefaultModelAssignmentUi {
    val providedLabel = providedLabel(providedRoster)
    val unreadableLabel = if (hasConfigTarget) MODEL_SETTINGS_DECRYPT_MESSAGE else null
    return DefaultModelAssignmentUi(
        modelType = modelType.toUi(),
        source =
            when {
                source == ModelSource.PROVIDED -> ModelSourceUi.PROVIDED
                localConfigId != null -> ModelSourceUi.ON_DEVICE
                else -> ModelSourceUi.API
            },
        currentModelName = displayName ?: providedLabel ?: unreadableLabel ?: "None Assigned",
        displayLabel = modelType.displayLabel,
        providerName =
            if (source == ModelSource.PROVIDED) {
                providerName ?: PROVIDED_PROVIDER_LABEL
            } else {
                providerName
            },
        presetName = presetName ?: providedLabel ?: unreadableLabel,
        modelId = if (source == ModelSource.PROVIDED) providedModelId ?: modelId else modelId,
        isMultimodal = isMultimodal,
    )
}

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
