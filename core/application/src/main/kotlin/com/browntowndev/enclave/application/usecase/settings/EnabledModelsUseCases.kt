package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.domain.model.config.EnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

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
 * ids is applied as the base set in the same atomic write as the toggle, so a
 * single toggle never wipes other enabled models and observers see one
 * emission; if disabling with no baseline or active assignments, the toggle
 * still marks the store seeded as empty so `isEnabled` reflects the disable
 * immediately. Enabling an already-seeded store skips the Room assignment
 * read entirely.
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
                val currentState = getState()
                val needsBaseline = !currentState.isSeeded
                val assignments =
                    if (enabled && currentState.isSeeded) {
                        emptyList()
                    } else {
                        defaultModelPort.observeDefaults().first()
                    }
                if (!enabled) {
                    val assignedSlots =
                        EnabledModelsPolicy.activeProvidedSlotsForModel(
                            modelId = normalized,
                            assignments = assignments,
                        )
                    if (assignedSlots.isNotEmpty()) {
                        return@withLock SetEnabledModelOutcome.BlockedByActiveAssignments(assignedSlots)
                    }
                }
                val unseededBaselineIds =
                    if (needsBaseline) {
                        EnabledModelsPolicy.normalizeIds(ids = baselineModelIds) +
                            EnabledModelsPolicy.assignedProvidedModelIds(assignments = assignments)
                    } else {
                        emptySet()
                    }
                setModelEnabled(
                    modelId = normalized,
                    enabled = enabled,
                    unseededBaselineIds = unseededBaselineIds,
                )
                SetEnabledModelOutcome.Updated
            }
        }
    }

/**
 * Performs one-time starter seeding of the Enabled Models allowlist.
 *
 * Returns [SeedEnabledModelsOutcome.EmptyStarterIds] without marking seeded
 * when [starterModelIds] normalizes to empty so callers retry once a real
 * catalog is loaded. Existing `PROVIDED` slot assignments are unioned into
 * the seed so upgrades never disable models already in use.
 */
class SeedEnabledModelsUseCase
    @Inject
    constructor(
        private val enabledModelsGuard: EnabledModelsGuard,
        private val defaultModelPort: DefaultModelPort,
        private val providedCatalogPort: ProvidedCatalogPort,
    ) {
        /**
         * Seeds from the roster's default-enabled set (ENC-1042).
         * User toggles still always win: seeding is one-time and never
         * overwrites an already-seeded allowlist.
         */
        suspend operator fun invoke(): SeedEnabledModelsOutcome =
            invoke(starterModelIds = providedCatalogPort.defaultEnabledModelIds.value)

        suspend operator fun invoke(starterModelIds: Set<String>): SeedEnabledModelsOutcome {
            val normalizedStarter = EnabledModelsPolicy.normalizeIds(ids = starterModelIds)
            if (normalizedStarter.isEmpty()) {
                return SeedEnabledModelsOutcome.EmptyStarterIds
            }
            return enabledModelsGuard.withLock {
                val assignedIds =
                    EnabledModelsPolicy.assignedProvidedModelIds(
                        assignments = defaultModelPort.observeDefaults().first(),
                    )
                seedIfUnseeded(starterModelIds = normalizedStarter + assignedIds)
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
