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
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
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

            ModelType.entries
                .filter { it != ModelType.UNASSIGNED }
                .forEach { modelType ->
                    val existing = currentAssignments[modelType]
                    if (
                        existing != null &&
                        isAssignmentValid(
                            existing,
                            localAssets,
                            apiAssets,
                            ttsProviders,
                            mediaProviders,
                            capabilities,
                            providedRosterModelIds =
                                observeProvidedRoster.current().roster.map { it.modelId }.toSet(),
                        )
                    ) {
                        return@forEach
                    }
                    val candidate =
                        pickCandidate(
                            modelType,
                            localAssets,
                            apiAssets,
                            ttsProviders,
                            mediaProviders,
                            capabilities,
                        ) ?: return@forEach
                    // A rejected candidate leaves the slot as-is; later slots still run.
                    setDefaultModelUseCase(
                        modelType = modelType,
                        target = candidate,
                    )
                }
        }

    }
