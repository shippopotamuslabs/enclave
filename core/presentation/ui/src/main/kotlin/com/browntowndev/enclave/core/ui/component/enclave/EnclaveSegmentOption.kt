package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

@Immutable
data class EnclaveSegmentOption(
    val label: String,
    val icon: ImageVector? = null,
    /** Small trailing chip after the label (ENC-1375 paywall "Save NN%"). */
    val trailingChipLabel: String? = null,
)
