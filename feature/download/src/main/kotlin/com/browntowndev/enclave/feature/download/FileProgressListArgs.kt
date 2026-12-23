package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

internal data class FileProgressListArgs(
    val files: List<FileProgressUiModel>,
    val optionalPacks: List<OptionalPackUiModel> = emptyList(),
    val downloadStatus: DownloadStatusUi,
    val postProcessProgress: Float?,
    val onDownloadOptionalPack: (String) -> Unit = {},
    val onRetryOptionalPack: (String) -> Unit = {},
    val onSkipOptionalPack: (String) -> Unit = {},
)
