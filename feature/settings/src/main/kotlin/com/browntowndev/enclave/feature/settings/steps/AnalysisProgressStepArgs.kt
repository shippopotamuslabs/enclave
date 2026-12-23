package com.browntowndev.enclave.feature.settings.steps

internal data class AnalysisProgressStepArgs(
    val currentPass: Int,
    val currentPassName: String?,
    val totalPasses: Int,
    val isComplete: Boolean,
    val errorMessage: String?,
    val onRetry: () -> Unit,
    val onBack: () -> Unit,
)
