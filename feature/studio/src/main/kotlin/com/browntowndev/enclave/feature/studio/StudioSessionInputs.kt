package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.studio.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase
import com.browntowndev.enclave.feature.studio.coordinators.StudioUiStateReducer
import javax.inject.Inject

/**
 * Use cases and the reducer that exist only to build [StudioSessionReadModel].
 * Grouped so [MultimodalViewModel] stays under the constructor-parameter threshold.
 */
class StudioSessionInputs
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        val observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase,
        val getMediaProviders: GetMediaProvidersUseCase,
        val getImageGenerationCapabilitiesUseCase: GetImageGenerationCapabilitiesUseCase,
        val studioUiStateReducer: StudioUiStateReducer,
        val getStudioCapablePresetsUseCase: GetStudioCapablePresetsUseCase,
        val observeEnabledMediaPickerModelsUseCase: ObserveEnabledMediaPickerModelsUseCase,
        val saveMediaProviderUseCase: SaveMediaProviderUseCase,
    )
