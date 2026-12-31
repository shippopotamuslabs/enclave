package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Ensures every [ModelType] slot ends up referencing an entity that still exists. Runs on
 * logout so guest mode keeps working with whatever local/API/TTS/media assets remain on
 * the device. Slots with a still-valid assignment are untouched; dangling or empty slots
 * are filled from the first available candidate, preferring local configs over API for
 * text slots. Slots with no viable candidate are left as-is.
 */
open class AutoAssignLocalModelsUseCase
    // ENC-1432 (LongParameterList): Hilt DI constructor: each parameter is a distinct injected port/use-case
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val getLocalModelAssetsUseCase: GetLocalModelAssetsUseCase,
        private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val getApiModelAssetsUseCase: GetApiModelAssetsUseCase,
        private val getTtsProvidersUseCase: GetTtsProvidersUseCase,
        private val getMediaProvidersUseCase: GetMediaProvidersUseCase,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val observeProvidedRoster: ObserveProvidedRosterUseCase,
    ) {
        open suspend operator fun invoke() {
            val currentAssignments = getDefaultModelsUseCase().first().associateBy { it.modelType }
            val localAssets = getLocalModelAssetsUseCase().first()
            val apiAssets = getApiModelAssetsUseCase().first()
            val ttsProviders = getTtsProvidersUseCase().first()
            val mediaProviders = getMediaProvidersUseCase().first()
            val capabilities = capabilityPort.getCapabilities()
            val roster =
                AutoAssignRoster(
                    localAssets = localAssets,
                    apiAssets = apiAssets,
                    ttsProviders = ttsProviders,
                    mediaProviders = mediaProviders,
                    capabilities = capabilities,
                )

            ModelType.entries
                .filter { it != ModelType.UNASSIGNED }
                .forEach { modelType ->
                    val existing = currentAssignments[modelType]
                    if (
                        existing != null &&
                        isAssignmentValid(
                            existing,
                            roster,
                            providedRosterModelIds =
                                observeProvidedRoster.current().roster.map { it.modelId }.toSet(),
                        )
                    ) {
                        return@forEach
                    }
                    val candidate =
                        pickCandidate(modelType, roster) ?: return@forEach
                    // A rejected candidate leaves the slot as-is; later slots still run.
                    setDefaultModelUseCase(
                        modelType = modelType,
                        target = candidate,
                    )
                }
        }

    }
