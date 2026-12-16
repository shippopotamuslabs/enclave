package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Shared presentation-state paths (ENC-901). One home for the core model
 * markers so [ForbiddenDomainTypeInUiState] and the UiState rules cannot
 * drift the way the ENC-651 path markers did. Each rule still owns its
 * own file and class suffix lists.
 */
internal object PresentationStateTargets {
    private val ANDROID_MODEL_FILE_SUFFIXES =
        listOf(
            "UiState.kt",
            "ViewState.kt",
            "Models.kt",
            "UiModels.kt",
            "UiModel.kt",
            "Ui.kt",
            "State.kt",
        )

    private val MUTABLE_CLASS_SUFFIXES = listOf("UiState", "State", "Ui")

    private val ANDROID_CLASS_SUFFIXES = listOf("UiState", "ViewState", "State", "Ui", "UiModel")

    fun isCorePresentationModelPath(path: String): Boolean =
        path.contains("/core/ui/model/") || path.contains("/core/ui/component/assignment/")

    /**
     * Feature, app, and shared presentation-model sources. Domain and
     * infrastructure trees are not presentation state.
     */
    fun isPresentationSource(path: String): Boolean {
        if (!EnclavePathFilters.isProductionMain(path)) return false
        if (isCorePresentationModelPath(path)) return true
        if (EnclavePathFilters.isFeatureModule(path)) return true
        return path.contains("/app/", ignoreCase = true)
    }

    fun isPresentationModelFile(path: String): Boolean {
        if (!isPresentationSource(path)) return false
        if (isCorePresentationModelPath(path)) return true
        return ANDROID_MODEL_FILE_SUFFIXES.any { suffix -> path.endsWith(suffix) }
    }

    fun isMutableStateClass(name: String): Boolean = MUTABLE_CLASS_SUFFIXES.any { suffix -> name.endsWith(suffix) }

    fun isAndroidStateClass(name: String): Boolean = ANDROID_CLASS_SUFFIXES.any { suffix -> name.endsWith(suffix) }

    /**
     * [ForbiddenDomainTypeInUiState] scope, unchanged: core model paths,
     * or a feature file whose name or class name is in that rule's lists.
     */
    fun isDomainRuleTarget(
        path: String,
        className: String,
        fileSuffixes: List<String>,
        classSuffixes: List<String>,
    ): Boolean {
        if (isCorePresentationModelPath(path)) return true
        if (!EnclavePathFilters.isFeatureModule(path)) return false
        val fileMatches = fileSuffixes.any { suffix -> path.endsWith(suffix) }
        val classMatches = classSuffixes.any { suffix -> className.endsWith(suffix) }
        return fileMatches || classMatches
    }

    /**
     * Whole presentation model files, plus type references that sit inside
     * a presentation state class hosted in some other feature or app file.
     */
    fun isAndroidTypeScope(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        if (!isPresentationSource(path)) return false
        if (isPresentationModelFile(path)) return true
        return element.parents.filterIsInstance<KtClass>().any { klass ->
            isAndroidStateClass(klass.name.orEmpty())
        }
    }
}
