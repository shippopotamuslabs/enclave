package com.browntowndev.enclave.feature.chat.artifactexport

import androidx.compose.ui.graphics.vector.ImageVector

internal data class WizardSelectableCardArgs(
    val selected: Boolean,
    val onClick: () -> Unit,
    val enabled: Boolean,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val showNavigationChevron: Boolean = true,
)
