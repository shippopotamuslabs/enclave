package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.EnclaveShimmer

data class DefaultAssignmentLoading(
    val isLoading: Boolean,
    val shimmer: EnclaveShimmer,
    val skeletonCount: Int,
)
