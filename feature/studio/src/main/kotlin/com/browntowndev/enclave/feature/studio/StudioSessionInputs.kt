package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.studio.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase
import com.browntowndev.enclave.feature.studio.coordinators.StudioUiStateReducer
import javax.inject.Inject

/**
 * Use cases and the reducer that exist only to build [StudioSessionReadModel].
 * Grouped so [MultimodalViewModel] stays under the constructor-parameter threshold.
 */
class StudioSessionInputs
    @Inject
    constructor(
        val observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase,
        val getMediaProviders: GetMediaProvidersUseCase,
        val getImageGenerationCapabilitiesUseCase: GetImageGenerationCapabilitiesUseCase,
        val studioUiStateReducer: StudioUiStateReducer,
        val getStudioCapablePresetsUseCase: GetStudioCapablePresetsUseCase,
    )
