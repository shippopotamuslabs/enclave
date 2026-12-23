package com.browntowndev.enclave.feature.settings.steps

internal data class FileImportStepArgs(
    val selectedFileNames: List<String>,
    val errorMessage: String?,
    val onPickFiles: () -> Unit,
    val onBack: () -> Unit,
    val onNext: () -> Unit,
    val canProceed: Boolean,
)
