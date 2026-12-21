package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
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

internal data class ProviderAssetOps<S, A>(
    val emptyState: () -> S, val withSheetOpen: (S, Boolean) -> S,
    val assetDraft: (S) -> A?, val selectedAsset: (S) -> A?,
    val selectedReusableAlias: (S) -> String?,
    val withCreatedDraft: (S, A) -> S,
    val withFieldChanged: (S, A) -> S,
    val withSelected: (S, A?) -> S,
    val withDiscovering: (S, Boolean) -> S,
    val withDiscoveryCleared: (S) -> S,
    val withDiscovered: (S, List<DiscoveredApiModel>, ApiModelDiscoveryScope, Boolean) -> S,
    val newDraft: () -> A,
    val resolveCredentialAlias: (S, A) -> String?,
    val selectedModelIdFor: (A) -> String?,
    val filterModels: (List<DiscoveredApiModel>, ApiProvider) -> List<DiscoveredApiModel>,
    val assetId: (A) -> String, val assetProvider: (A) -> ApiProviderUi,
    val assetBaseUrl: (A) -> String?, val assetCredentialAlias: (A) -> String,
    val assetUseAsDefault: (A) -> Boolean,
    val setDefaultForId: suspend (SettingsAssignmentUseCases, String) -> Unit,
    val clearDefault: suspend (SettingsAssignmentUseCases) -> Unit,
    val saveDraft: suspend (A, String, String?) -> String,
    val deleteById: suspend (SettingsAssignmentUseCases?, String) -> Unit,
    val labels: ProviderAssetLabels,
)

/** Shared provider-asset lifecycle (ENC-793 slices 9-10); pinned by the TTS and LiveVoice coordinator tests. */
internal class ProviderAssetCoordinatorSupport<S, A>(
    private val apiProviderUseCases: SettingsApiProviderUseCases,
    private val errorHandler: ViewModelErrorHandler,
    private val ops: ProviderAssetOps<S, A>,
) {
    private fun handler(label: ProviderAssetLabel) =
        errorHandler.coroutineExceptionHandler(label.operation, label.devMessage, label.userMessage, FailureClassification.EXPECTED)
    fun showSheet(state: MutableStateFlow<S>, show: Boolean) = state.update { ops.withSheetOpen(it, show) }
    fun fetchModels(scope: CoroutineScope, state: MutableStateFlow<S>, currentApiKey: MutableStateFlow<String>) {
        val draft = ops.assetDraft(state.value) ?: ops.selectedAsset(state.value) ?: return
        val credentialAlias = ops.resolveCredentialAlias(state.value, draft)
        if (currentApiKey.value.isBlank() && credentialAlias == null) return
        state.update { ops.withDiscovering(it, true) }
        scope.launch(handler(ops.labels.fetch)) {
            try {
                val provider = ops.assetProvider(draft).toDomain()
                val result =
                    apiProviderUseCases.discoverApiModels(
                        ApiModelDiscoveryRequest(
                            provider,
                            currentApiKey.value,
                            credentialAlias,
                            ops.assetBaseUrl(draft),
                            ops.selectedModelIdFor(draft),
                        ),
                    )
                val models = ops.filterModels(result.models, provider)
                state.update { ops.withDiscovered(it, models, result.scope, result.isTruncated) }
            } finally {
                state.update { ops.withDiscovering(it, false) }
            }
        }
    }
    fun startCreate(state: MutableStateFlow<S>) = state.update { ops.withCreatedDraft(it, ops.newDraft()) }
    fun fieldChange(
        scope: CoroutineScope,
        state: MutableStateFlow<S>,
        currentApiKey: MutableStateFlow<String>,
        assignmentsUseCases: SettingsAssignmentUseCases,
        asset: A,
    ) {
        val previousDraft = ops.assetDraft(state.value) ?: ops.selectedAsset(state.value)
        val discoveryScopeChanged =
            previousDraft?.let { ops.assetProvider(it) } != ops.assetProvider(asset) ||
                previousDraft?.let { ops.assetBaseUrl(it) } != ops.assetBaseUrl(asset) ||
                previousDraft?.let { ops.assetCredentialAlias(it) } != ops.assetCredentialAlias(asset)
        state.update { ops.withFieldChanged(it, asset) }
        if (ops.assetId(asset).isNotBlank()) {
            scope.launch(handler(ops.labels.defaultUpdate)) {
                if (ops.assetUseAsDefault(asset)) {
                    ops.setDefaultForId(assignmentsUseCases, ops.assetId(asset))
                } else if (previousDraft?.let { ops.assetUseAsDefault(it) } == true) {
                    ops.clearDefault(assignmentsUseCases)
                }
            }
        }
        if (discoveryScopeChanged) {
            state.update { ops.withDiscoveryCleared(it) }
            fetchModels(scope, state, currentApiKey)
        }
    }
    fun select(scope: CoroutineScope, state: MutableStateFlow<S>, currentApiKey: MutableStateFlow<String>, asset: A?) {
        state.update { ops.withSelected(it, asset) }
        currentApiKey.value = ""
        if (asset != null) fetchModels(scope, state, currentApiKey)
    }
    fun save(
        scope: CoroutineScope,
        state: MutableStateFlow<S>,
        currentApiKey: MutableStateFlow<String>,
        assignmentsUseCases: SettingsAssignmentUseCases,
        onSuccess: () -> Unit,
    ) {
        val draft = ops.assetDraft(state.value) ?: return
        val sourceCredentialAlias = if (currentApiKey.value.isBlank()) ops.selectedReusableAlias(state.value) else null
        scope.launch(handler(ops.labels.save)) {
            val savedId = ops.saveDraft(draft, currentApiKey.value, sourceCredentialAlias)
            if (ops.assetUseAsDefault(draft)) ops.setDefaultForId(assignmentsUseCases, savedId)
            currentApiKey.value = ""
            state.update { ops.emptyState() }
            onSuccess()
        }
    }
    fun delete(scope: CoroutineScope, idValue: String, assignmentsUseCases: SettingsAssignmentUseCases? = null) {
        scope.launch(handler(ops.labels.delete)) { ops.deleteById(assignmentsUseCases, idValue) }
    }
}
