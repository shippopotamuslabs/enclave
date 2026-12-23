package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun findReusableCredentialMatch(
    apiAssets: Flow<List<ApiModelAsset>>,
    mediaAssets: Flow<List<MediaProviderAsset>>,
    ttsAssets: Flow<List<TtsProviderAsset>>,
    liveVoiceAssets: Flow<List<LiveVoiceProviderAsset>>,
    provider: ApiProvider,
    credentialAlias: String?,
    excludeMediaProviderId: MediaProviderId? = null,
): ReusableCredentialMatch? {
    if (credentialAlias.isNullOrBlank()) return null
    return apiAssets
        .first()
        .firstOrNull { asset ->
            asset.credentials.provider == provider &&
                asset.credentials.credentialAlias == credentialAlias
        }?.let { asset ->
            ReusableCredentialMatch(
                credentialAlias = asset.credentials.credentialAlias,
                displayName = asset.credentials.displayName,
            )
        }
        ?: mediaAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.id != excludeMediaProviderId &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
        ?: ttsAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
        ?: liveVoiceAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
}

internal fun buildSearchSkillEditorState(
    persisted: SettingsData,
    transient: SearchSkillTransientState,
    currentTavilyApiKey: String,
    currentExaApiKey: String,
): SearchSkillEditorUiState =
    SearchSkillEditorUiState(
        isEditing = transient.isEditing,
        enabled = transient.enabled ?: persisted.searchEnabled,
        selectedProvider = transient.selectedProvider ?: persisted.searchProvider.toUi(),
        tavilyKeyPresent = persisted.tavilyKeyPresent,
        exaKeyPresent = persisted.exaKeyPresent,
        currentTavilyApiKey = currentTavilyApiKey,
        currentExaApiKey = currentExaApiKey,
        showSwitchAlert = persisted.showSearchProviderSwitchAlert,
    )

internal fun ByokConfigureViewModel.onCustomHeaderChange(
    index: Int,
    header: CustomHeaderUi,
) {
    val draft = byokState.apiState.value.presetDraft ?: return
    byokState.apiState.value =
        byokState.apiState.value.copy(
            presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { this[index] = header }),
        )
}
