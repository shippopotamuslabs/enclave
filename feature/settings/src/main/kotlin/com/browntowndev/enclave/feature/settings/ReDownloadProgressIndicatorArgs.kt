package com.browntowndev.enclave.feature.settings

internal data class ReDownloadProgressIndicatorArgs(
    val reDownloadProgress: ReDownloadProgressUi?,
    val onDownloadClick: () -> Unit,
    val downloadContentDescription: String,
    val completeContentDescription: String,
    val failedContentDescription: String,
    val reofferDownloadOnFailed: Boolean,
)
