package com.browntowndev.enclave.feature.chat.components

/** Banner actions (ENC-1437 grouping): stop, dismiss, and open diff/PR entries. */
data class CacSessionBannerCallbacks(
    val onStopClick: () -> Unit,
    val onDismiss: () -> Unit,
    val onDiffClick: () -> Unit = {},
    val onPrClick: () -> Unit = {},
)
