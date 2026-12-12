package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtParameter

/**
 * Enforces [contracts/ARCHITECTURE_RULES.md] §4.3 — presentation data classes must not embed domain types.
 *
 * Trigger (ENC-651): in feature modules, data classes in *UiState.kt / *ViewState.kt /
 * *Models.kt / *UiModels.kt files, or named *UiState / *ViewState / *UiModel in any
 * feature file (state classes often live beside their screen, not in a matching file).
 * *UiModel is included: it is the established presentation-model suffix in features and
 * carries the same boundary obligation — false-positive risk is low because a data class
 * ending UiModel in a feature is by definition presentation state. In
 * :core:presentation:ui, data classes under core/ui/model/ and
 * core/ui/component/assignment/ (real package paths; the old
 * "/core/presentation/ui/model/" markers never matched, ENC-651).
 */
class ForbiddenDomainTypeInUiState(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDomainTypeInUiState",
            severity = Severity.CodeSmell,
            description =
                "Presentation *UiState / *ViewState / *UiModel / *Models data classes must not embed domain types. " +
                    "Map domain → presentation in the ViewModel or mapper boundary.",
            debt = Debt.FIVE_MINS,
        )

    private var domainImportedTypes: Set<String> = emptySet()
    private var filePath: String = ""

    override fun visitKtFile(file: KtFile) {
        domainImportedTypes = emptySet()
        filePath = file.virtualFilePath ?: ""
        super.visitKtFile(file)
    }

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        domainImportedTypes =
            DomainTypeReference.collectDomainImportedTypes(importDirective, domainImportedTypes)
    }

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)

        if (domainImportedTypes.isEmpty()) {
            return
        }
        if (!klass.hasModifier(KtTokens.DATA_KEYWORD)) {
            return
        }

        val className = klass.name ?: return
        if (!isPresentationStateFileOrClass(className)) {
            return
        }
        klass.primaryConstructorParameters.forEach { parameter ->
            val typeText = parameter.typeReference?.text ?: return@forEach
            if (DomainTypeReference.isAllowedType(typeText)) {
                return@forEach
            }
            if (!DomainTypeReference.typeReferencesDomain(typeText, domainImportedTypes)) {
                return@forEach
            }

            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(parameter),
                    message =
                        "Presentation class `$className` must not expose domain type `$typeText`. " +
                            "Map at the ViewModel/mapper boundary. See contracts/ARCHITECTURE_RULES.md §4.3.",
                ),
            )
        }
    }

    private fun isPresentationStateFileOrClass(className: String): Boolean {
        // ENC-231/ENC-524: :core:presentation:ui model classes are presentation state too,
        // including the assignment-selection component models (mirrors + String IDs).
        // Real paths: …/enclave/core/ui/model/, …/enclave/core/ui/component/assignment/.
        if (filePath.contains("/core/ui/model/") || filePath.contains("/core/ui/component/assignment/")) {
            return true
        }
        if (!EnclavePathFilters.isFeatureModule(filePath)) {
            return false
        }
        val fileMatches =
            PRESENTATION_FILE_SUFFIXES.any { suffix -> filePath.endsWith(suffix) }
        val classMatches =
            PRESENTATION_CLASS_SUFFIXES.any { suffix -> className.endsWith(suffix) }
        return fileMatches || classMatches
    }

    companion object {
        private val PRESENTATION_FILE_SUFFIXES =
            listOf("UiState.kt", "ViewState.kt", "Models.kt", "UiModels.kt")
        private val PRESENTATION_CLASS_SUFFIXES =
            listOf("UiState", "ViewState", "UiModel")
    }
}
