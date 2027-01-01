package com.browntowndev.enclave.feature.chat.components

/** Banner actions (ENC-1437 grouping): stop, dismiss, and open changes/PR/steps entries. */
data class CacSessionBannerCallbacks(
    val onStopClick: () -> Unit,
    val onDismiss: () -> Unit,
    val onChangesClick: () -> Unit = {},
    val onPrClick: () -> Unit = {},
    val onStepsClick: () -> Unit = {},
)
