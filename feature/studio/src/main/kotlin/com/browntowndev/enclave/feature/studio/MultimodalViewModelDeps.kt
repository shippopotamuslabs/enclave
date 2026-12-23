package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioMediaActionsCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioRemoteCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioResolvedModelCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioSpeechCoordinator
import javax.inject.Inject

/**
 * Session coordinators for [MultimodalViewModel]. Grouped so the ViewModel
 * stays under the constructor-parameter threshold (ENC-943; same pattern
 * as StudioSessionInputs).
 */
class MultimodalSessionCoordinators
    @Inject
    constructor(
        val generationCoordinator: StudioGenerationCoordinator,
        val albumSelectionCoordinator: StudioAlbumSelectionCoordinator,
        val speechCoordinator: StudioSpeechCoordinator,
        val playbackCoordinator: StudioPlaybackCoordinator,
        val capabilitiesCoordinator: StudioCapabilitiesCoordinator,
        val remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator,
    )

/** Prompt/action coordinators for [MultimodalViewModel] (ENC-943 grouping). */
class MultimodalActionCoordinators
    @Inject
    constructor(
        val promptCoordinator: StudioPromptCoordinator,
        val mediaActionsCoordinator: StudioMediaActionsCoordinator,
        val overrideCoordinator: StudioModelOverrideCoordinator,
        val resolvedModelCoordinator: StudioResolvedModelCoordinator,
        val optionalPackCoordinator: InFeatureOptionalPackCoordinator,
    )

/** Persisted media-type use cases for [MultimodalViewModel] (ENC-943 grouping). */
class MultimodalMediaTypeUseCases
    @Inject
    constructor(
        val getSelectedStudioMediaType: GetSelectedStudioMediaTypeUseCase,
        val setSelectedStudioMediaType: SetSelectedStudioMediaTypeUseCase,
    )

/** Inputs for [MultimodalViewModel.onEditMedia]: one edit/rehydrate request. */
data class MediaRehydrateRequest(
    val assetId: String?,
    val rehydrateIds: List<String> = emptyList(),
    val rehydrateUris: List<String> = emptyList(),
    val rehydrateTypes: List<String> = emptyList(),
    val rehydratePrompts: List<String> = emptyList(),
    val fromUserAction: Boolean = false,
)
