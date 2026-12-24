package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsPolicy
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetByokModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetLocalModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** Observes changes to the persisted BYOK (OpenRouter) enabled-presets state (ENC-1045). */
class ObserveByokEnabledModelsUseCase
    @Inject
    constructor(
        private val byokEnabledModelsPort: ByokEnabledModelsPort,
    ) {
        operator fun invoke(): Flow<ByokEnabledModelsState> = byokEnabledModelsPort.observeState()
    }

/**
 * Enables or disables one OpenRouter BYOK configuration (ENC-1045).
 *
 * Disabling is blocked when any slot still references the configuration.
 * When unseeded, the currently visible OpenRouter configuration ids unioned
 * with actively assigned API ids form the baseline in the same atomic write:
 * disabling X seeds with (visible - X), enabling seeds with all visible ids.
 * Enabling a seeded store skips the assignment read entirely.
 */
class SetByokModelEnabledUseCase
    @Inject
    constructor(
        private val byokEnabledModelsGuard: ByokEnabledModelsGuard,
        private val defaultModelPort: DefaultModelPort,
        private val apiModelPort: ApiModelPort,
    ) {
        suspend operator fun invoke(
            configId: String,
            enabled: Boolean,
        ): SetByokModelEnabledOutcome {
            val normalized = configId.trim()
            if (normalized.isEmpty()) {
                return SetByokModelEnabledOutcome.InvalidModelId
            }
            return byokEnabledModelsGuard.withLock {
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
                        ByokEnabledModelsPolicy.activeApiSlotsForModel(
                            configId = normalized,
                            assignments = assignments,
                        )
                    if (assignedSlots.isNotEmpty()) {
                        return@withLock SetByokModelEnabledOutcome.BlockedByActiveAssignments(assignedSlots)
                    }
                }
                val unseededBaselineIds =
                    if (needsBaseline) {
                        val openRouterConfigIds = visibleOpenRouterConfigIds()
                        // Only OpenRouter assigned ids join the baseline
                        // (ENC-1045 R1): an assigned non-OpenRouter config
                        // is not part of the BYOK set and must not seed it.
                        openRouterConfigIds +
                            ByokEnabledModelsPolicy
                                .assignedApiConfigIds(assignments = assignments)
                                .filter { it in openRouterConfigIds }
                    } else {
                        emptySet()
                    }
                setModelEnabled(
                    configId = normalized,
                    enabled = enabled,
                    unseededBaselineIds = unseededBaselineIds,
                )
                SetByokModelEnabledOutcome.Updated
            }
        }

        private suspend fun visibleOpenRouterConfigIds(): Set<String> {
            val credentials = apiModelPort.observeAllCredentials().first()
            val openRouterCredentialIds =
                credentials.filter { it.provider == ApiProvider.OPENROUTER }.mapTo(HashSet()) { it.id }
            val configurations = apiModelPort.observeAllConfigurations().first()
            return ByokEnabledModelsPolicy.normalizeIds(
                configurations
                    .filter { it.apiCredentialsId in openRouterCredentialIds }
                    .map { it.id.value },
            )
        }
    }

/** Observes changes to the persisted local enabled-models state (ENC-1045). */
class ObserveLocalEnabledModelsUseCase
    @Inject
    constructor(
        private val localEnabledModelsPort: LocalEnabledModelsPort,
    ) {
        operator fun invoke(): Flow<LocalEnabledModelsState> = localEnabledModelsPort.observeState()
    }

/**
 * Enables or disables one local configuration (ENC-1045).
 *
 * Mirrors [SetByokModelEnabledUseCase]: disabling is blocked by active slot
 * assignments, and the first toggle while unseeded seeds from every currently
 * visible local configuration id unioned with actively assigned local ids.
 */
class SetLocalModelEnabledUseCase
    @Inject
    constructor(
        private val localEnabledModelsGuard: LocalEnabledModelsGuard,
        private val defaultModelPort: DefaultModelPort,
        private val localModelPort: LocalModelPort,
    ) {
        suspend operator fun invoke(
            configId: String,
            enabled: Boolean,
        ): SetLocalModelEnabledOutcome {
            val normalized = configId.trim()
            if (normalized.isEmpty()) {
                return SetLocalModelEnabledOutcome.InvalidModelId
            }
            return localEnabledModelsGuard.withLock {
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
                        LocalEnabledModelsPolicy.activeLocalSlotsForModel(
                            configId = normalized,
                            assignments = assignments,
                        )
                    if (assignedSlots.isNotEmpty()) {
                        return@withLock SetLocalModelEnabledOutcome.BlockedByActiveAssignments(assignedSlots)
                    }
                }
                val unseededBaselineIds =
                    if (needsBaseline) {
                        visibleLocalConfigIds() +
                            LocalEnabledModelsPolicy.assignedLocalConfigIds(assignments = assignments)
                    } else {
                        emptySet()
                    }
                setModelEnabled(
                    configId = normalized,
                    enabled = enabled,
                    unseededBaselineIds = unseededBaselineIds,
                )
                SetLocalModelEnabledOutcome.Updated
            }
        }

        private suspend fun visibleLocalConfigIds(): Set<String> {
            val assets = localModelPort.observeAllLocalAssets().first()
            return LocalEnabledModelsPolicy.normalizeIds(
                assets.flatMap { asset -> asset.configurations.map { it.id.value } },
            )
        }
    }
