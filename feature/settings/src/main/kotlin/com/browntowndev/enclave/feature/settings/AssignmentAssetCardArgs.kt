package com.browntowndev.enclave.feature.settings

internal data class AssignmentAssetCardArgs(
    val title: String,
    val subtitle: String,
    val presetCount: Int,
    val isMultimodal: Boolean = false,
    val onClick: () -> Unit,
)
