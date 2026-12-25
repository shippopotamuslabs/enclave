package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Local (on-device) service resolution for [InferenceFactoryImpl]: slot
 * resolution and the explicit override-config resolution, including the
 * shared-identity reuse and single-local-engine cache rules. Extracted
 * verbatim from InferenceFactoryImpl (ENC-795). The active-service cache is
 * owned by [ActiveServiceCache]; the factory passes the cache itself plus
 * its API registry and its local llama factory (ENC-917 slice 2).
 */
// ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
internal class LocalInferenceServiceResolver(
    private val localModelRepository: LocalModelPort,
    private val defaultModelRepository: DefaultModelPort,
    private val apiAssignmentResolver: ApiAssignmentResolver,
    private val cache: ActiveServiceCache,
    private val localLlamaServiceFactory: LocalLlamaInferenceServiceFactory,
    private val resolveOrCreateVaultedService: suspend (ModelType, ApiAssignmentResolution.Vaulted) -> LlmInferencePort,
    private val observeAccountPresenceUseCase: ObserveAccountPresenceUseCase,
) {
    /**
     * Resolves a local inference service for an explicit override config id,
     * bypassing slot assignment. Keys the active-service cache on the override
     * config id so the override preset's model weights are loaded.
     */
    // ENC-943 (ThrowsCount): resolution failure paths rethrow after releasing the inference lock; grouping rejected: extraction would scatter this cohesive declaration.
    @Suppress("ThrowsCount")
    suspend fun resolveLocalServiceForConfigId(
        configId: com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId,
    ): LlmInferencePort {
        // Use a synthetic ModelType.MAIN key for the override slot so it never
        // collides with the FAST/THINKING slot caches and gets its own lifecycle.
        val overrideSlot = ModelType.MAIN

        val asset =
            try {
                localModelRepository.getAssetByConfigId(configId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw InferenceModelNotConfiguredException("Failed to fetch override asset for config $configId", e)
            }
        if (asset == null) {
            throw InferenceModelNotConfiguredException("No override asset found for config $configId")
        }

        val filename = asset.metadata.localFileName
        val extension = filename.substringAfterLast('.', "")
        val requestedIdentity =
            ServiceIdentity.Local(
                modelSha256 = asset.metadata.sha256,
                extension = extension,
            )

        return getOrCreateLocalService(overrideSlot, requestedIdentity, extension)
    }

    // ENC-943 (CyclomaticComplexMethod, complexity 15): provider/source resolution dispatch; grouping rejected: extraction would scatter this cohesive declaration.
    // ENC-943 (ThrowsCount): resolution failure paths rethrow after releasing the inference lock; grouping rejected: extraction would scatter this cohesive declaration.
    @Suppress("CyclomaticComplexMethod", "ThrowsCount")
    suspend fun resolveService(
        modelType: ModelType,
        defaultAssignment: DefaultModelAssignment? = null,
    ): LlmInferencePort {
        val assignment = defaultAssignment ?: defaultModelRepository.getDefault(modelType)
        if (assignment == null) {
            throw InferenceModelNotConfiguredException("No default assignment for $modelType")
        }
        val isNoAccount = observeAccountPresenceUseCase().first().isNoAccount
        resolveCloudAssignment(modelType, assignment, isNoAccount)?.let { return it }

        val localConfigId = assignment.localConfigId
        if (localConfigId == null) {
            throw InferenceModelNotConfiguredException("No local or API config assigned for $modelType")
        }

        val asset =
            try {
                localModelRepository.getAssetByConfigId(localConfigId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw InferenceModelNotConfiguredException("Failed to fetch asset for config $localConfigId ($modelType)", e)
            }

        if (asset == null) {
            throw InferenceModelNotConfiguredException("No asset found for config $localConfigId ($modelType)")
        }

        val filename = asset.metadata.localFileName
        val extension = filename.substringAfterLast('.', "")
        val requestedIdentity =
            ServiceIdentity.Local(
                modelSha256 = asset.metadata.sha256,
                extension = extension,
            )

        return getOrCreateLocalService(modelType, requestedIdentity, extension)
    }

    // ENC-943 (ThrowsCount): resolution failure paths rethrow after releasing the inference lock; grouping rejected: extraction would scatter this cohesive declaration.
    @Suppress("ThrowsCount")
    private suspend fun resolveCloudAssignment(
        modelType: ModelType,
        assignment: DefaultModelAssignment,
        isNoAccount: Boolean,
    ): LlmInferencePort? {
        if (modelType == ModelType.VISION) {
            if (isNoAccount) {
                throw InferenceModelNotConfiguredException(
                    "Cloud models are unavailable without an account.",
                )
            }
            val apiConfigId =
                assignment.apiConfigId
                    ?: throw InferenceModelNotConfiguredException("Vision slot is API-only and requires an API configuration.")
            return when (val resolution = apiAssignmentResolver.resolve(modelType, apiConfigId)) {
                is ApiAssignmentResolution.Mismatch -> {
                    apiAssignmentResolver.reportMismatch(resolution, isTerminalFailure = true)
                    throw InferenceModelNotConfiguredException(resolution.userMessage)
                }
                is ApiAssignmentResolution.Vaulted -> {
                    resolveOrCreateVaultedService(modelType, resolution)
                }
            }
        }

        val apiConfigId = assignment.apiConfigId
        if (!isNoAccount && apiConfigId != null) {
            when (val resolution = apiAssignmentResolver.resolve(modelType, apiConfigId)) {
                is ApiAssignmentResolution.Mismatch -> {
                    val isTerminalFailure = assignment.localConfigId == null
                    apiAssignmentResolver.reportMismatch(resolution, isTerminalFailure = isTerminalFailure)
                    if (isTerminalFailure) {
                        throw InferenceModelNotConfiguredException(resolution.userMessage)
                    }
                    // Fallback to on-device logic below only when a local config is also assigned.
                }
                is ApiAssignmentResolution.Vaulted -> {
                    return resolveOrCreateVaultedService(modelType, resolution)
                }
            }
        }
        return null
    }

    /**
     * The one mutex-guarded local cache-resolution block (ENC-795), shared by
     * the slot path and the override-config path, which differ only in the
     * slot key: identity hit returns the cached service, a shared identity
     * reuses the existing service, otherwise every local engine is evicted
     * (single-local-engine constraint) before creating and storing the new
     * service.
     */
    @Suppress("ReturnCount")
    private suspend fun getOrCreateLocalService(
        slot: ModelType,
        requestedIdentity: ServiceIdentity.Local,
        extension: String,
    ): LlmInferencePort =
        cache.withLock {
            if (cache.identityFor(slot) == requestedIdentity) {
                return@withLock requireNotNull(cache.serviceFor(slot)) {
                    "Active service for $slot was checked present above"
                }
            }

            // Check if ANY other modelType is already using this exact local identity
            val existingEntry = cache.findEntryByIdentity(requestedIdentity)
            if (existingEntry != null) {
                val existingService =
                    requireNotNull(cache.serviceFor(existingEntry.key)) {
                        "Active service for the existing identity was checked present above"
                    }
                cache.removeServiceFor(slot)
                cache.store(slot, requestedIdentity, existingService)
                return@withLock existingService
            }

            // Enforce single local engine constraint to prevent OOM
            cache.localIdentitySlots().forEach { key ->
                cache.removeServiceFor(key)
            }

            cache.removeServiceFor(slot)

            val newService = localLlamaServiceFactory.createLocalService(extension = extension, modelType = slot)

            cache.store(slot, requestedIdentity, newService)
            return@withLock newService
        }
}
