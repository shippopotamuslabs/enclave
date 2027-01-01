package com.browntowndev.enclave.feature.studio.components

/** Label and layout options for [SettingRow] (ENC-1439 grouping). */
data class SettingRowConfig(
    val label: String,
    val subLabel: String = "",
    val stacked: Boolean = false,
    val controlFullWidth: Boolean = false,
)
