package com.browntowndev.enclave.detekt

/**
 * Presentation state the UiState rules scan (ENC-901). Feature and app
 * sources, plus the shared model trees in `:core:presentation:ui`.
 * Domain and infrastructure `*State` types are not presentation state.
 */
internal object PresentationStateTargets {
    private val MODEL_FILE_SUFFIXES =
        listOf("UiState.kt", "ViewState.kt", "Models.kt", "UiModels.kt", "Ui.kt")

    private val MUTABLE_CLASS_SUFFIXES = listOf("UiState", "State", "Ui")

    fun isPresentationSource(path: String): Boolean {
        if (!EnclavePathFilters.isProductionMain(path)) return false
        return EnclavePathFilters.isFeatureModule(path) ||
            path.contains("/app/", ignoreCase = true) ||
            path.contains("/core/ui/model/", ignoreCase = true) ||
            path.contains("/core/ui/component/assignment/", ignoreCase = true)
    }

    fun isPresentationModelFile(path: String): Boolean {
        if (!isPresentationSource(path)) return false
        if (path.contains("/core/ui/model/", ignoreCase = true)) return true
        if (path.contains("/core/ui/component/assignment/", ignoreCase = true)) return true
        return MODEL_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix) }
    }

    fun isMutableStateClass(name: String): Boolean = MUTABLE_CLASS_SUFFIXES.any { suffix -> name.endsWith(suffix) }
}
