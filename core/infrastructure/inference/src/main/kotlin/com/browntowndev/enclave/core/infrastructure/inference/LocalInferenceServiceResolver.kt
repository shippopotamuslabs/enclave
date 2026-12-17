package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Host surface for [LocalInferenceServiceResolver], implemented once by
 * [InferenceFactoryImpl]'s forwarding object. The active-service cache, its
 * lock, and local service construction stay owned by the factory; the
 * resolver drives them through this contract (the [OpenAiSingleTurnHost]
 * pattern).
 */
internal interface LocalServiceResolverHost {
    val localModelRepository: LocalModelPort
    val defaultModelRepository: DefaultModelPort
    val apiAssignmentResolver: ApiAssignmentResolver
    val mutex: Mutex
    val activeIdentities: MutableMap<ModelType, FactoryServiceIdentity>
    val activeServices: MutableMap<ModelType, LlmInferencePort>

    suspend fun removeServiceFor(modelType: ModelType)

    suspend fun resolveOrCreateApiService(
        modelType: ModelType,
        resolved: ApiAssignmentResolution.Resolved,
    ): LlmInferencePort

    fun createLocalService(
        extension: String,
        modelType: ModelType,
    ): LlmInferencePort
}

/**
 * Local (on-device) service resolution for [InferenceFactoryImpl]: slot
 * resolution and the explicit override-config resolution, including the
 * shared-identity reuse and single-local-engine cache rules. Extracted
 * verbatim from InferenceFactoryImpl (ENC-795).
 */
internal class LocalInferenceServiceResolver(
    private val host: LocalServiceResolverHost,
) {
    private val localModelRepository get() = host.localModelRepository
    private val defaultModelRepository get() = host.defaultModelRepository
    private val apiAssignmentResolver get() = host.apiAssignmentResolver
    private val mutex get() = host.mutex
    private val activeIdentities get() = host.activeIdentities
    private val activeServices get() = host.activeServices

    /**
     * Resolves a local inference service for an explicit override config id,
     * bypassing slot assignment. Keys the active-service cache on the override
     * config id so the override preset's model weights are loaded.
     */
    @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongMethod", "ThrowsCount")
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
            InferenceFactoryImpl.ServiceIdentity.Local(
                modelSha256 = asset.metadata.sha256,
                extension = extension,
            )

        return mutex.withLock {
            if (activeIdentities[overrideSlot] == requestedIdentity) {
                return@withLock requireNotNull(activeServices[overrideSlot]) {
                    "Active service for the override slot was checked present above"
                }
            }

            // Check if ANY other modelType is already using this exact local identity
            val existingEntry = activeIdentities.entries.find { it.value == requestedIdentity }
            if (existingEntry != null) {
                val existingService =
                    requireNotNull(activeServices[existingEntry.key]) {
                        "Active service for the existing identity was checked present above"
                    }
                host.removeServiceFor(overrideSlot)
                activeServices[overrideSlot] = existingService
                activeIdentities[overrideSlot] = requestedIdentity
                return@withLock existingService
            }

            // Enforce single local engine constraint to prevent OOM
            val localIdentitiesToClose =
                activeIdentities
                    .filterValues { it is InferenceFactoryImpl.ServiceIdentity.Local }
                    .keys
                    .toList()
            localIdentitiesToClose.forEach { key ->
                host.removeServiceFor(key)
            }

            host.removeServiceFor(overrideSlot)

            val newService = host.createLocalService(extension, overrideSlot)

            activeServices[overrideSlot] = newService
            activeIdentities[overrideSlot] = requestedIdentity
            return newService
        }
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod", "LongMethod", "ThrowsCount")
    suspend fun resolveService(
        modelType: ModelType,
        defaultAssignment: DefaultModelAssignment? = null,
    ): LlmInferencePort {
        val assignment = defaultAssignment ?: defaultModelRepository.getDefault(modelType)
        if (assignment == null) {
            throw InferenceModelNotConfiguredException("No default assignment for $modelType")
        }

        if (modelType == ModelType.VISION) {
            val apiConfigId =
                assignment.apiConfigId
                    ?: throw InferenceModelNotConfiguredException("Vision slot is API-only and requires an API configuration.")
            when (val resolution = apiAssignmentResolver.resolve(modelType, apiConfigId)) {
                is ApiAssignmentResolution.Mismatch -> {
                    apiAssignmentResolver.reportMismatch(resolution, isTerminalFailure = true)
                    throw InferenceModelNotConfiguredException(resolution.userMessage)
                }
                is ApiAssignmentResolution.Resolved -> {
                    return host.resolveOrCreateApiService(modelType, resolution)
                }
            }
        }

        val apiConfigId = assignment.apiConfigId
        if (apiConfigId != null) {
            when (val resolution = apiAssignmentResolver.resolve(modelType, apiConfigId)) {
                is ApiAssignmentResolution.Mismatch -> {
                    val isTerminalFailure = assignment.localConfigId == null
                    apiAssignmentResolver.reportMismatch(resolution, isTerminalFailure = isTerminalFailure)
                    if (isTerminalFailure) {
                        throw InferenceModelNotConfiguredException(resolution.userMessage)
                    }
                    // Fallback to on-device logic below only when a local config is also assigned.
                }
                is ApiAssignmentResolution.Resolved -> {
                    return host.resolveOrCreateApiService(modelType, resolution)
                }
            }
        }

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
            InferenceFactoryImpl.ServiceIdentity.Local(
                modelSha256 = asset.metadata.sha256,
                extension = extension,
            )

        return mutex.withLock {
            if (activeIdentities[modelType] == requestedIdentity) {
                return@withLock requireNotNull(activeServices[modelType]) {
                    "Active service for $modelType was checked present above"
                }
            }

            // Check if ANY other modelType is already using this exact local identity
            val existingEntry = activeIdentities.entries.find { it.value == requestedIdentity }
            if (existingEntry != null) {
                val existingService =
                    requireNotNull(activeServices[existingEntry.key]) {
                        "Active service for the existing identity was checked present above"
                    }
                host.removeServiceFor(modelType)
                activeServices[modelType] = existingService
                activeIdentities[modelType] = requestedIdentity
                return@withLock existingService
            }

            // Enforce single local engine constraint to prevent OOM
            val localIdentitiesToClose =
                activeIdentities
                    .filterValues { it is InferenceFactoryImpl.ServiceIdentity.Local }
                    .keys
                    .toList()
            localIdentitiesToClose.forEach { key ->
                host.removeServiceFor(key)
            }

            host.removeServiceFor(modelType)

            val newService = host.createLocalService(extension, modelType)

            activeServices[modelType] = newService
            activeIdentities[modelType] = requestedIdentity
            return newService
        }
    }
}
