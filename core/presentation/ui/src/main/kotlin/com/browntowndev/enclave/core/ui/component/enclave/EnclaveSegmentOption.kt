package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

@Immutable
data class EnclaveSegmentOption(
    val label: String,
    val icon: ImageVector? = null,
)
