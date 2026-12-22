package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The factory's active-service cache (ENC-795): owns the identity and
 * service maps plus the mutex that guards them, so collaborators receive
 * this cache instead of the factory's live mutable maps and lock. The maps
 * and the mutex are private: all access goes through the accessor methods
 * below, and compound operations that must run under the lock go through
 * [withLock], inside which callers use only the non-locking accessors.
 */
internal class ActiveServiceCache {
    private val activeIdentities: MutableMap<ModelType, ServiceIdentity> = mutableMapOf()
    private val activeServices: MutableMap<ModelType, LlmInferencePort> = mutableMapOf()
    private val mutex: Mutex = Mutex()

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }

    /**
     * Compound get-or-create under the cache lock, in the order every resolver
     * uses: identity hit returns the cached service, otherwise the previous
     * service for the slot is removed (closed when unshared), [create] builds
     * and wraps the replacement, and the result is stored — all inside the
     * lock, exactly as the former per-resolver blocks did.
     */
    suspend fun getOrCreate(
        modelType: ModelType,
        identity: ServiceIdentity,
        create: suspend () -> LlmInferencePort,
    ): LlmInferencePort = withLock {
        if (identityFor(modelType) == identity) {
            return@withLock requireNotNull(serviceFor(modelType)) {
                "Active service for $modelType was checked present above"
            }
        }
        removeServiceFor(modelType)
        val service = create()
        store(modelType, identity, service)
        service
    }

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
