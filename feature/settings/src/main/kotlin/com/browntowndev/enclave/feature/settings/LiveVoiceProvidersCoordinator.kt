package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.LiveVoiceProviderDraft
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

internal class LiveVoiceProvidersCoordinator
    @Inject
    constructor(
        apiProviderUseCases: SettingsApiProviderUseCases,
        private val liveVoiceUseCases: SettingsLiveVoiceUseCases,
        errorHandler: ViewModelErrorHandler,
    ) {
        private val support =
            ProviderAssetCoordinatorSupport<LiveVoiceProviderAssetUi, LiveVoiceProviderId>(
                apiProviderUseCases,
                errorHandler,
                ProviderAssetOps<LiveVoiceProviderAssetUi, LiveVoiceProviderId>(
                    newDraft = { LiveVoiceProviderAssetUi(provider = ApiProviderUi.GOOGLE) },
                    // LiveVoice passes any non-blank selected model through without TTS candidate gating.
                    selectedModelIdFor = { asset -> asset.modelName?.takeIf(String::isNotBlank) },
                    filterModels = { models, provider, _ -> models.filterLiveVoiceModels(provider) },
                    setDefaultForId = { assignments, id, _ ->
                        assignments
                            .setDefaultModel(ModelType.LIVE_VOICE, DefaultModelTarget.LiveVoice(id))
                            .failureOrNull()
                            ?.let { throw it }
                    },
                    clearDefault = { assignments, _ -> assignments.clearDefaultModel(ModelType.LIVE_VOICE) },
                    saveDraft = { asset, apiKey, sourceAlias -> saveLiveVoiceDraft(liveVoiceUseCases, asset, apiKey, sourceAlias) },
                    delete = { assignments, id ->
                        if (assignments == null) {
                            liveVoiceUseCases.deleteLiveVoiceProvider(id)
                        } else {
                            deleteLiveVoiceProviderWithDefaultClearing(liveVoiceUseCases, assignments, id)
                        }
                    },
                    labels =
                        ProviderAssetLabels(
                            fetch =
                                ProviderAssetLabel(
                                    "settings.providers.liveVoice.models.fetch",
                                    "Failed to fetch Live Voice provider models",
                                    "Failed to fetch models",
                                ),
                            defaultUpdate =
                                ProviderAssetLabel(
                                    "settings.providers.liveVoice.default.update",
                                    "Failed to update default Live Voice provider",
                                    "Failed to update setting",
                                ),
                            save =
                                ProviderAssetLabel(
                                    "settings.providers.liveVoice.save",
                                    "Failed to save Live Voice provider",
                                    "Failed to save provider",
                                ),
                            delete =
                                ProviderAssetLabel(
                                    "settings.providers.liveVoice.delete",
                                    "Failed to delete Live Voice provider",
                                    "Failed to delete provider",
                                ),
                        ),
                ),
            )

        fun onShowLiveVoiceProvidersSheet(
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            show: Boolean,
        ) = support.showSheet(liveVoiceState, show)

        fun onFetchLiveVoiceModels(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
        ) = support.fetchModels(scope, liveVoiceState, currentApiKey)

        fun onStartCreateLiveVoiceProviderAsset(liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>) =
            support.startCreate(liveVoiceState)

        fun onLiveVoiceAssetFieldChange(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            asset: LiveVoiceProviderAssetUi,
        ) = support.fieldChange(scope, liveVoiceState, currentApiKey, assignmentsUseCases, asset)

        fun onSelectLiveVoiceProviderAsset(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            asset: LiveVoiceProviderAssetUi?,
        ) = support.select(scope, liveVoiceState, currentApiKey, asset)

        fun onSaveLiveVoiceProvider(
            scope: CoroutineScope,
            liveVoiceState: MutableStateFlow<LiveVoiceProvidersTransientState>,
            currentApiKey: MutableStateFlow<String>,
            assignmentsUseCases: SettingsAssignmentUseCases,
            onSuccess: () -> Unit,
        ) = support.save(scope, liveVoiceState, currentApiKey, assignmentsUseCases, onSuccess)

        fun onDeleteLiveVoiceProviderAsset(
            scope: CoroutineScope,
            id: LiveVoiceProviderId,
            assignmentsUseCases: SettingsAssignmentUseCases,
        ) = support.delete(scope, id, assignmentsUseCases)
    }

/** Maps a LiveVoice asset draft to its save use case and returns the typed saved id. */
internal suspend fun saveLiveVoiceDraft(
    liveVoiceUseCases: SettingsLiveVoiceUseCases,
    asset: LiveVoiceProviderAssetUi,
    apiKey: String,
    sourceCredentialAlias: String?,
): LiveVoiceProviderId =
    liveVoiceUseCases
        .saveLiveVoiceProvider(
            LiveVoiceProviderDraft(
                id = LiveVoiceProviderId(asset.id),
                displayName = asset.displayName,
                provider = asset.provider.toDomain(),
                modelName = asset.modelName,
                voiceName = asset.voiceName,
                baseUrl = asset.baseUrl,
                credentialAlias = asset.credentialAlias,
                apiKey = apiKey,
                sourceCredentialAlias = sourceCredentialAlias,
            ),
        ).getOrNull() ?: throw IllegalStateException("Operation failed")

/**
 * Deletes a LiveVoice provider, clearing the LIVE_VOICE default slot first
 * when it is the current default so no dangling FK to the provider remains.
 */
internal suspend fun deleteLiveVoiceProviderWithDefaultClearing(
    liveVoiceUseCases: SettingsLiveVoiceUseCases,
    assignmentsUseCases: SettingsAssignmentUseCases,
    id: LiveVoiceProviderId,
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
