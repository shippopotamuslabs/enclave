package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import kotlinx.coroutines.CoroutineScope

/**
 * Optional-pack actions for Studio. Kept off [MultimodalViewModel] so the
 * ViewModel stays under the function-count threshold.
 */
internal class StudioOptionalPackActions(
    private val coordinator: InFeatureOptionalPackCoordinator,
    private val scope: CoroutineScope,
) {
    fun onDownload() = coordinator.onDownload(scope)

    fun onDecline() = coordinator.onDecline(scope)

    fun onRepair() = coordinator.onRepair(scope)

    fun onUnassign() = coordinator.onUnassign(scope)
}
