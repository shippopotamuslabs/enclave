package com.browntowndev.enclave.feature.settings

/** Lab list, effective selection, and toggle callbacks for the provider picker (ENC-1438 grouping). */
internal data class ProviderLabSelection(
    val labs: List<String>,
    val selectedLabs: Set<String>,
    val onToggleLab: (String) -> Unit,
    val onSelectAllLabs: (Boolean) -> Unit,
)
