package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.sync.Mutex

/**
 * The factory's active-service cache (ENC-795): owns the identity and
 * service maps plus the mutex that guards them, so collaborators receive
 * this cache instead of the factory's live mutable maps and lock. The maps
 * are exposed read/write only through this type; [InferenceFactoryImpl]
 * keeps field aliases to the same map instances for its reflective test
 * surface.
 */
internal class ActiveServiceCache(
    val activeIdentities: MutableMap<ModelType, ServiceIdentity> = mutableMapOf(),
    val activeServices: MutableMap<ModelType, LlmInferencePort> = mutableMapOf(),
) {
    val mutex: Mutex = Mutex()

    fun identityFor(modelType: ModelType): ServiceIdentity? = activeIdentities[modelType]

    fun serviceFor(modelType: ModelType): LlmInferencePort? = activeServices[modelType]

    fun store(
        modelType: ModelType,
        identity: ServiceIdentity,
        service: LlmInferencePort,
    ) {
        activeServices[modelType] = service
        activeIdentities[modelType] = identity
    }

    fun findEntryByIdentity(identity: ServiceIdentity): Map.Entry<ModelType, ServiceIdentity>? =
        activeIdentities.entries.find { it.value == identity }

    fun localIdentitySlots(): List<ModelType> =
        activeIdentities
            .filterValues { it is ServiceIdentity.Local }
            .keys
            .toList()

    suspend fun removeServiceFor(modelType: ModelType) {
        val currentIdentity = activeIdentities[modelType] ?: return
        val currentService = activeServices[modelType] ?: return

        activeServices.remove(modelType)
        activeIdentities.remove(modelType)

        // If no other modelType is using this identity, close the session
        if (activeIdentities.none { it.value == currentIdentity }) {
            currentService.closeSession()
        }
    }
}
