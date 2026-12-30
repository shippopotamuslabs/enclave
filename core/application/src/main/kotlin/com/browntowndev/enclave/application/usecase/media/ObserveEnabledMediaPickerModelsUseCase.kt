package com.browntowndev.enclave.application.usecase.media

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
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
        private val backoff: FalCatalogRateLimitBackoff,
    ) {
        suspend operator fun invoke(
            capability: MediaCapability,
            requiredTask: MediaTask? = null,
            currentAssignmentKeys: Set<String> = emptySet(),
        ): List<MediaPickerModel> {
            if (backoff.isRateLimited()) return emptyList()
            val presets = mediaProviderRepository.getMediaProviders().first()
            val required = requiredTask?.let { setOf(it) }.orEmpty()
            val categories = falCategoriesFor(capability, requiredTask)
            val providedFetch = fetchFalCategories("", categories)
            val provided = ApiProviderModelPolicy.filterMediaModels(providedFetch.models, capability, required)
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
            if (providedFetch.stopAll) return rows
            val vaultAliases =
                presets.filter { it.provider == ApiProvider.FAL }
                    .map { it.credentialAlias.trim() }
                    .filter { ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it) != null }
                    .distinct()
            val byokState = byokFalMediaEnabledModelsPort.getState()
            for (alias in vaultAliases) {
                val fetch = fetchFalCategories(alias, categories)
                val fallback = fetch.models.mapTo(HashSet()) { byokFalMediaEnabledKey(alias, it.id) }
                rows +=
                    ApiProviderModelPolicy.filterMediaModels(fetch.models, capability, required).mapNotNull { model ->
                        toPicker(
                            MediaPickerModelSource.BYOK_FAL, model, alias,
                            byokState.isEnabled(byokFalMediaEnabledKey(alias, model.id), fallback),
                        )
                    }
                if (fetch.stopAll) break
            }
            return rows
        }

        private data class FetchCategoriesResult(
            val models: List<DiscoveredApiModel>,
            val stopAll: Boolean,
        )

        private sealed interface CategoryFetchOutcome {
            data class Loaded(
                val models: List<DiscoveredApiModel>,
            ) : CategoryFetchOutcome

            data object StopAll : CategoryFetchOutcome

            data object StopCredential : CategoryFetchOutcome

            data object SkipCategory : CategoryFetchOutcome
        }

        private suspend fun fetchFalCategories(
            credential: String,
            categories: List<String>,
        ): FetchCategoriesResult {
            val models = mutableListOf<DiscoveredApiModel>()
            val seenIds = mutableSetOf<String>()
            for (category in categories) {
                when (val outcome = fetchSingleFalCategory(credential, category)) {
                    is CategoryFetchOutcome.Loaded ->
                        outcome.models.filterTo(models) { seenIds.add(it.id) }
                    CategoryFetchOutcome.StopAll ->
                        return FetchCategoriesResult(models = models, stopAll = true)
                    CategoryFetchOutcome.StopCredential ->
                        return FetchCategoriesResult(models = models, stopAll = false)
                    CategoryFetchOutcome.SkipCategory -> Unit
                }
            }
            return FetchCategoriesResult(models = models, stopAll = false)
        }

        private suspend fun fetchSingleFalCategory(
            credential: String,
            category: String,
        ): CategoryFetchOutcome =
            when (
                val outcome =
                    backoff.runGuarded(credential = credential) {
                        apiModelCatalogPort.fetchFalCatalogPage(
                            credential = credential,
                            category = category,
                        ).models
                    }
            ) {
                is FalCatalogCallOutcome.Success -> CategoryFetchOutcome.Loaded(outcome.value)
                is FalCatalogCallOutcome.BackoffActive ->
                    if (backoff.isRateLimited(null)) CategoryFetchOutcome.StopAll else CategoryFetchOutcome.StopCredential
                is FalCatalogCallOutcome.Failed -> classifyCategoryFailure(outcome.error)
            }

        private fun classifyCategoryFailure(error: ApiModelCatalogException): CategoryFetchOutcome =
            when (error.errorCode) {
                ApiModelCatalogErrorCode.RATE_LIMITED ->
                    if (error.isUpstreamRateLimit) CategoryFetchOutcome.StopCredential else CategoryFetchOutcome.StopAll
                ApiModelCatalogErrorCode.UNAUTHENTICATED,
                ApiModelCatalogErrorCode.NOT_ENTITLED,
                -> CategoryFetchOutcome.StopAll
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                -> CategoryFetchOutcome.StopCredential
                ApiModelCatalogErrorCode.NETWORK_ERROR,
                ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
                ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR,
                ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
                -> CategoryFetchOutcome.SkipCategory
            }
    }

internal fun falCategoriesFor(
    capability: MediaCapability,
    requiredTask: MediaTask?,
): List<String> =
    when (requiredTask) {
        MediaTask.TEXT_TO_IMAGE -> listOf("text-to-image")
        MediaTask.EDIT_IMAGE -> listOf("image-to-image")
        MediaTask.TEXT_TO_VIDEO -> listOf("text-to-video")
        MediaTask.IMAGE_TO_VIDEO -> listOf("image-to-video")
        null ->
            when (capability) {
                MediaCapability.IMAGE -> listOf("text-to-image", "image-to-image")
                MediaCapability.VIDEO -> listOf("text-to-video", "image-to-video")
                MediaCapability.MUSIC -> listOf("text-to-audio")
            }
    }
