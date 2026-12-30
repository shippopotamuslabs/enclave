package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.ProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.byokFalMediaEnabledKey
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Which catalog a [MediaPickerModel] came from (ENC-1315). Local rows stay on the existing Studio path until the Studio slice merges them. */
enum class MediaPickerModelSource {
    BYOK_FAL,
    PROVIDED_FAL,
}

/**
 * One enabled model for a media picker. [credentialAlias] is blank for
 * Provided rows and `vaulted:<id>` for BYOK rows, so assignment
 * materialization can tell the generation branch apart. [presetAssetIds]
 * lists saved preset rows for the same model and branch (empty when none).
 * A caller-supplied current assignment is listed even when disabled.
 */
data class MediaPickerModel(
    val source: MediaPickerModelSource,
    val modelId: String,
    val displayName: String,
    val capability: MediaCapability,
    val tasks: Set<MediaTask>,
    val credentialAlias: String = "",
    val presetAssetIds: List<MediaProviderId> = emptyList(),
    val isEnabled: Boolean = true,
    val isCurrentAssignment: Boolean = false,
) {
    /** Key a caller passes back as its current assignment. */
    val selectionKey: String get() = "$source:$credentialAlias:$modelId"
}

/**
 * The picker data source for media selection (ENC-1315): enabled Fal models
 * by capability and task, across Enclave Cloud (blank credential) and BYOK
 * (vaulted aliases stored on existing Fal preset rows). Enabled state mirrors
 * `ProvidedMediaEnabledModelsState` per source: unseeded enables every
 * discovered model, seeded membership is authoritative. A failed fetch
 * contributes no rows; cancellation propagates.
 */
class ObserveEnabledMediaPickerModelsUseCase
    @Inject
    constructor(
        private val apiModelCatalogPort: ApiModelCatalogPort,
        private val mediaProviderRepository: MediaProviderPort,
        private val providedMediaEnabledModelsPort: ProvidedMediaEnabledModelsPort,
        private val byokFalMediaEnabledModelsPort: ByokFalMediaEnabledModelsPort,
    ) {
        suspend operator fun invoke(
            capability: MediaCapability,
            requiredTask: MediaTask? = null,
            currentAssignmentKeys: Set<String> = emptySet(),
        ): List<MediaPickerModel> {
            val presets = mediaProviderRepository.getMediaProviders().first()
            val required = requiredTask?.let { setOf(it) }.orEmpty()
            val provided =
                fetchFal("").let { ApiProviderModelPolicy.filterMediaModels(it, capability, required) }
            val providedState = providedMediaEnabledModelsPort.getState()
            val providedFallback = provided.mapTo(HashSet()) { it.id }
            fun toPicker(
                source: MediaPickerModelSource,
                model: DiscoveredApiModel,
                credentialAlias: String,
                enabled: Boolean,
            ): MediaPickerModel? {
                val isCurrent = "$source:$credentialAlias:${model.id}" in currentAssignmentKeys
                if (!enabled && !isCurrent) return null
                return MediaPickerModel(
                    source = source,
                    modelId = model.id,
                    displayName = model.name?.takeIf { it.isNotBlank() } ?: model.id,
                    capability = capability,
                    tasks = model.tasks,
                    credentialAlias = credentialAlias,
                    presetAssetIds =
                        presets
                            .filter {
                                it.provider == ApiProvider.FAL && it.modelName == model.id &&
                                    it.credentialAlias.trim() == credentialAlias
                            }
                            .map { it.id },
                    isEnabled = enabled,
                    isCurrentAssignment = isCurrent,
                )
            }
            val rows =
                provided.mapNotNull { model ->
                    toPicker(
                        MediaPickerModelSource.PROVIDED_FAL, model, "",
                        providedState.isEnabled(model.id, providedFallback),
                    )
                }.toMutableList()
            val vaultAliases =
                presets.filter { it.provider == ApiProvider.FAL }
                    .map { it.credentialAlias.trim() }
                    .filter { ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it) != null }
                    .distinct()
            val byokState = byokFalMediaEnabledModelsPort.getState()
            vaultAliases.forEach { alias ->
                val catalog = fetchFal(alias)
                val fallback = catalog.mapTo(HashSet()) { byokFalMediaEnabledKey(alias, it.id) }
                rows +=
                    ApiProviderModelPolicy.filterMediaModels(catalog, capability, required).mapNotNull { model ->
                        toPicker(
                            MediaPickerModelSource.BYOK_FAL, model, alias,
                            byokState.isEnabled(byokFalMediaEnabledKey(alias, model.id), fallback),
                        )
                    }
            }
            return rows
        }


        private suspend fun fetchFal(credential: String): List<DiscoveredApiModel> =
            try {
                apiModelCatalogPort.fetchModels(provider = ApiProvider.FAL, credential = credential).models
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
    }
