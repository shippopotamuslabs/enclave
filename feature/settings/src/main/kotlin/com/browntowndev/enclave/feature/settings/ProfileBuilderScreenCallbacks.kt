package com.browntowndev.enclave.feature.settings

internal data class ProfileBuilderScreenCallbacks(
    val onBack: () -> Unit,
    val onModelSelected: (String) -> Unit,
    val onFilesSelected: (uris: List<String>, names: List<String>) -> Unit,
    val onProceedFromFiles: () -> Unit,
    val onStartAnalysis: () -> Unit,
    val onProfileEdited: (String) -> Unit,
    val onSaveProfile: () -> Unit,
    val onGoToStep: (Int) -> Unit,
)
