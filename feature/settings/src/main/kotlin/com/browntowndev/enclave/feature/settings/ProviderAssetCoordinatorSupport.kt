package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryRequest
import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryResult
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

/**
 * Reusable credential wins over the draft's own alias; blank aliases never
 * resolve. Shared by the generic transient state and the BYOK coordinator,
 * whose state carries extra preset/connection fields (ENC-793 slice 12).
 */
internal fun resolveReusableCredentialAlias(selectedReusableAlias: String?, assetCredentialAlias: String): String? =
    selectedReusableAlias?.takeIf { it.isNotBlank() } ?: assetCredentialAlias.takeIf { it.isNotBlank() }

/** Source alias for a save: the selected reusable credential only when no fresh key was typed. */
internal fun saveSourceCredentialAlias(selectedReusableAlias: String?, currentApiKey: String): String? =
    if (currentApiKey.isBlank()) selectedReusableAlias else null

/** Single discovery-request construction shared by the generic lifecycle and BYOK fetch paths. */
internal suspend fun fetchDiscoveredApiModels(
    apiProviderUseCases: SettingsApiProviderUseCases,
    provider: ApiProvider,
    currentApiKey: String,
    credentialAlias: String?,
    baseUrl: String?,
    selectedModelId: String?,
): ApiModelDiscoveryResult =
    apiProviderUseCases.discoverApiModels(
        ApiModelDiscoveryRequest(provider, currentApiKey, credentialAlias, baseUrl, selectedModelId),
    )

internal data class ProviderAssetLabels(
    val fetch: ProviderAssetLabel,
    val defaultUpdate: ProviderAssetLabel,
    val save: ProviderAssetLabel,
    val delete: ProviderAssetLabel,
)

/**
 * Only the hooks that genuinely vary between provider kinds; state
 * transformers live on [ProviderAssetTransientState], IDs flow typed via [ID].
 * The asset-aware hooks (filter, defaults, discovery scope, save alias)
 * exist for Media, whose slots/filtering depend on capability and tasks;
 * kinds without capability-specific scope or alias handling use the defaults.
 */
internal data class ProviderAssetOps<A : ProviderAssetUi<*>, ID>(
    val newDraft: () -> A,
    val selectedModelIdFor: (A) -> String?,
    val filterModels: (List<DiscoveredApiModel>, ApiProvider, A) -> List<DiscoveredApiModel>,
    val setDefaultForId: suspend (SettingsAssignmentUseCases, ID, A) -> Unit,
    val clearDefault: suspend (SettingsAssignmentUseCases, A) -> Unit,
    val discoveryScopeChanged: (A?, A) -> Boolean = { previous, asset ->
        previous?.provider != asset.provider || previous?.baseUrl != asset.baseUrl ||
            previous?.credentialAlias != asset.credentialAlias
    },
    val saveCredentialAlias: (String?, A, String) -> String? = { selected, _, apiKey ->
        saveSourceCredentialAlias(selected, apiKey)
    },
    val saveDraft: suspend (A, String, String?) -> ID,
    val delete: suspend (SettingsAssignmentUseCases?, ID) -> Unit,
    val labels: ProviderAssetLabels,
)

/**
 * Shared provider-asset lifecycle (ENC-793 slices 9-11); pinned by the TTS,
 * LiveVoice, and Media coordinator tests.
 *
 * BYOK (slice 12) keeps its own lifecycle — preset-scoped model, connection-test
 * fingerprints, credential-only save, deletion-helper routing — and shares only
 * the discovery/credential primitives above.
 */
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
                    fetchDiscoveredApiModels(
                        apiProviderUseCases, provider, currentApiKey.value, credentialAlias, draft.baseUrl,
                        ops.selectedModelIdFor(draft),
                    )
                val models = ops.filterModels(result.models, provider, draft)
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
    ): Boolean {
        val previousDraft = state.value.assetDraft ?: state.value.selectedAsset
        val discoveryScopeChanged = ops.discoveryScopeChanged(previousDraft, asset)
        state.update { it.withFieldChanged(asset) }
        if (asset.id.isNotBlank()) {
            scope.launch(handler(ops.labels.defaultUpdate)) {
                if (asset.useAsDefault) {
                    ops.setDefaultForId(assignmentsUseCases, asset.assetId, asset)
                } else if (previousDraft?.useAsDefault == true) {
                    ops.clearDefault(assignmentsUseCases, previousDraft)
                }
            }
        }
        if (discoveryScopeChanged) {
            state.update { it.withDiscoveryCleared() }
            fetchModels(scope, state, currentApiKey)
        }
        return discoveryScopeChanged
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
        val sourceCredentialAlias =
            ops.saveCredentialAlias(state.value.selectedReusableApiCredentialAlias, draft, currentApiKey.value)
        scope.launch(handler(ops.labels.save)) {
            val savedId = ops.saveDraft(draft, currentApiKey.value, sourceCredentialAlias)
            if (draft.useAsDefault) ops.setDefaultForId(assignmentsUseCases, savedId, draft)
            currentApiKey.value = ""
            state.update { it.resetToEmpty() }
            onSuccess()
        }
    }
    fun delete(scope: CoroutineScope, id: ID, assignmentsUseCases: SettingsAssignmentUseCases? = null) =
        scope.launch(handler(ops.labels.delete)) { ops.delete(assignmentsUseCases, id) }
}
