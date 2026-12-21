package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ProviderAssetLabel(val operation: String, val devMessage: String, val userMessage: String)

internal data class ProviderAssetLabels(
    val fetch: ProviderAssetLabel,
    val defaultUpdate: ProviderAssetLabel,
    val save: ProviderAssetLabel,
    val delete: ProviderAssetLabel,
)

/**
 * Only the hooks that genuinely vary between TTS and LiveVoice; state
 * transformers live on [ProviderAssetTransientState], IDs flow typed via [ID].
 */
internal data class ProviderAssetOps<A, ID>(
    val newDraft: () -> A,
    val selectedModelIdFor: (A) -> String?,
    val filterModels: (List<DiscoveredApiModel>, ApiProvider) -> List<DiscoveredApiModel>,
    val setDefaultForId: suspend (SettingsAssignmentUseCases, ID) -> Unit,
    val clearDefault: suspend (SettingsAssignmentUseCases) -> Unit,
    val saveDraft: suspend (A, String, String?) -> ID,
    val deleteById: suspend (SettingsAssignmentUseCases, ID) -> Unit,
    val deleteOnly: suspend (ID) -> Unit,
    val labels: ProviderAssetLabels,
)

/** Shared provider-asset lifecycle (ENC-793 slices 9-10); pinned by the TTS and LiveVoice coordinator tests. */
internal class ProviderAssetCoordinatorSupport<A, ID>(
    private val apiProviderUseCases: SettingsApiProviderUseCases,
    private val errorHandler: ViewModelErrorHandler,
    private val ops: ProviderAssetOps<A, ID>,
) where A : ProviderAssetUi<ID> {
    private fun handler(label: ProviderAssetLabel) =
        errorHandler.coroutineExceptionHandler(label.operation, label.devMessage, label.userMessage, FailureClassification.EXPECTED)
    fun showSheet(state: MutableStateFlow<ProviderAssetTransientState<A>>, show: Boolean) =
        state.update { it.withSheetOpen(show) }
    fun fetchModels(
        scope: CoroutineScope,
        state: MutableStateFlow<ProviderAssetTransientState<A>>,
        currentApiKey: MutableStateFlow<String>,
    ) {
        val draft = state.value.assetDraft ?: state.value.selectedAsset ?: return
        val credentialAlias = state.value.resolveCredentialAlias(draft)
        if (currentApiKey.value.isBlank() && credentialAlias == null) return
        state.update { it.withDiscovering(true) }
        scope.launch(handler(ops.labels.fetch)) {
            try {
                val provider = draft.provider.toDomain()
                val result =
                    apiProviderUseCases.discoverApiModels(
                        ApiModelDiscoveryRequest(
                            provider,
                            currentApiKey.value,
                            credentialAlias,
                            draft.baseUrl,
                            ops.selectedModelIdFor(draft),
                        ),
                    )
                val models = ops.filterModels(result.models, provider)
                state.update { it.withDiscovered(models, result.scope, result.isTruncated) }
            } finally {
                state.update { it.withDiscovering(false) }
            }
        }
    }
    fun startCreate(state: MutableStateFlow<ProviderAssetTransientState<A>>) = state.update { it.withCreatedDraft(ops.newDraft()) }
    fun fieldChange(
        scope: CoroutineScope,
        state: MutableStateFlow<ProviderAssetTransientState<A>>,
        currentApiKey: MutableStateFlow<String>,
        assignmentsUseCases: SettingsAssignmentUseCases,
        asset: A,
    ) {
        val previousDraft = state.value.assetDraft ?: state.value.selectedAsset
        val discoveryScopeChanged =
            previousDraft?.provider != asset.provider ||
                previousDraft?.baseUrl != asset.baseUrl ||
                previousDraft?.credentialAlias != asset.credentialAlias
        state.update { it.withFieldChanged(asset) }
        if (asset.id.isNotBlank()) {
            scope.launch(handler(ops.labels.defaultUpdate)) {
                if (asset.useAsDefault) {
                    ops.setDefaultForId(assignmentsUseCases, asset.assetId)
                } else if (previousDraft?.useAsDefault == true) {
                    ops.clearDefault(assignmentsUseCases)
                }
            }
        }
        if (discoveryScopeChanged) {
            state.update { it.withDiscoveryCleared() }
            fetchModels(scope, state, currentApiKey)
        }
    }
    fun select(
        scope: CoroutineScope,
        state: MutableStateFlow<ProviderAssetTransientState<A>>,
        currentApiKey: MutableStateFlow<String>,
        asset: A?,
    ) {
        state.update { it.withSelected(asset) }
        currentApiKey.value = ""
        if (asset != null) fetchModels(scope, state, currentApiKey)
    }
    fun save(
        scope: CoroutineScope,
        state: MutableStateFlow<ProviderAssetTransientState<A>>,
        currentApiKey: MutableStateFlow<String>,
        assignmentsUseCases: SettingsAssignmentUseCases,
        onSuccess: () -> Unit,
    ) {
        val draft = state.value.assetDraft ?: return
        val sourceCredentialAlias = if (currentApiKey.value.isBlank()) state.value.selectedReusableApiCredentialAlias else null
        scope.launch(handler(ops.labels.save)) {
            val savedId = ops.saveDraft(draft, currentApiKey.value, sourceCredentialAlias)
            if (draft.useAsDefault) ops.setDefaultForId(assignmentsUseCases, savedId)
            currentApiKey.value = ""
            state.update { it.resetToEmpty() }
            onSuccess()
        }
    }
    fun delete(scope: CoroutineScope, id: ID, assignmentsUseCases: SettingsAssignmentUseCases) =
        scope.launch(handler(ops.labels.delete)) { ops.deleteById(assignmentsUseCases, id) }
    fun delete(scope: CoroutineScope, id: ID) =
        scope.launch(handler(ops.labels.delete)) { ops.deleteOnly(id) }
}
