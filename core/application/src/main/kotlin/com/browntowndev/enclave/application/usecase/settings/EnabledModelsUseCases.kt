package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serializes cross-store checks and writes between the DataStore allowlist
 * ([EnabledModelsPort]) and Room slot assignments (`DefaultModelPort`).
 *
 * Without this shared mutex, disabling/seeding a model and assigning it to a
 * `PROVIDED` slot could interleave across separate storage engines and leave
 * an actively assigned model disabled.
 */
@Singleton
class EnabledModelsGuard
    @Inject
    constructor(
        private val enabledModelsPort: EnabledModelsPort,
    ) {
        private val mutex = Mutex()

        /** Executes [block] while holding the cross-store allowlist/assignment lock. */
        suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }

        /** Reads the current persisted allowlist state. */
        suspend fun state(): EnabledModelsState = enabledModelsPort.getState()

        /** Applies [enabled] to an already-validated model id under the caller's lock. */
        suspend fun setModelEnabled(
            modelId: String,
            enabled: Boolean,
        ) {
            enabledModelsPort.setModelEnabled(modelId, enabled)
        }

        /** Seeds the allowlist if unseeded under the caller's lock. */
        suspend fun seedIfUnseeded(starterModelIds: Set<String>): Boolean =
            enabledModelsPort.seedIfUnseeded(starterModelIds)
    }

/** Observes changes to the persisted Enabled Models allowlist state. */
class ObserveEnabledModelsUseCase
    @Inject
    constructor(
        private val enabledModelsPort: EnabledModelsPort,
    ) {
        operator fun invoke(): Flow<EnabledModelsState> = enabledModelsPort.observeState()
    }

/**
 * Enables or disables a single cloud model in the allowlist.
 *
 * Disabling is blocked when any `PROVIDED` slot still references the model so
 * active defaults never point at a disabled id. When called while the store is
 * still unseeded, [baselineModelIds] unioned with actively assigned `PROVIDED`
 * ids are seeded first so a single toggle never wipes other enabled models; if
 * disabling with no baseline or active assignments, the toggle still marks the
 * store seeded as empty so `isEnabled` reflects the disable immediately.
 */
class SetModelEnabledUseCase
    @Inject
    constructor(
        private val enabledModelsGuard: EnabledModelsGuard,
        private val defaultModelPort: DefaultModelPort,
    ) {
        suspend operator fun invoke(
            modelId: String,
            enabled: Boolean,
            baselineModelIds: Set<String> = emptySet(),
        ): SetEnabledModelOutcome {
            val normalized = modelId.trim()
            if (normalized.isEmpty()) {
                return SetEnabledModelOutcome.InvalidModelId
            }
            return enabledModelsGuard.withLock {
                val assignments = defaultModelPort.observeDefaults().first()
                if (!enabled) {
                    val assignedSlots = EnabledModelsPolicy.activeProvidedSlotsForModel(normalized, assignments)
                    if (assignedSlots.isNotEmpty()) {
                        return@withLock SetEnabledModelOutcome.BlockedByActiveAssignments(assignedSlots)
                    }
                }
                val currentState = enabledModelsGuard.state()
                if (!currentState.isSeeded) {
                    val seedBaseline =
                        EnabledModelsPolicy.normalizeIds(baselineModelIds) +
                            EnabledModelsPolicy.assignedProvidedModelIds(assignments)
                    if (seedBaseline.isNotEmpty()) {
                        enabledModelsGuard.seedIfUnseeded(seedBaseline)
                    }
                }
                enabledModelsGuard.setModelEnabled(normalized, enabled)
                SetEnabledModelOutcome.Updated
            }
        }
    }

/**
 * Performs one-time starter seeding of the Enabled Models allowlist.
 *
 * Returns `false` without marking seeded when [starterModelIds] normalizes to
 * empty so callers retry once a real catalog is loaded. Existing `PROVIDED`
 * slot assignments are unioned into the seed so upgrades never disable models
 * already in use.
 */
class SeedEnabledModelsUseCase
    @Inject
    constructor(
        private val enabledModelsGuard: EnabledModelsGuard,
        private val defaultModelPort: DefaultModelPort,
    ) {
        suspend operator fun invoke(starterModelIds: Set<String>): Boolean {
            val normalizedStarter = EnabledModelsPolicy.normalizeIds(starterModelIds)
            if (normalizedStarter.isEmpty()) {
                return false
            }
            return enabledModelsGuard.withLock {
                val assignedIds =
                    EnabledModelsPolicy.assignedProvidedModelIds(
                        defaultModelPort.observeDefaults().first(),
                    )
                enabledModelsGuard.seedIfUnseeded(normalizedStarter + assignedIds)
            }
        }
    }

/** Checks whether [modelId] is enabled, falling back to [fallbackCatalogIds] while unseeded. */
class IsModelEnabledUseCase
    @Inject
    constructor(
        private val enabledModelsPort: EnabledModelsPort,
    ) {
        suspend operator fun invoke(
            modelId: String,
            fallbackCatalogIds: Set<String> = emptySet(),
        ): Boolean = enabledModelsPort.getState().isEnabled(modelId, fallbackCatalogIds)
    }
