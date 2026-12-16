package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * One-shot events stay on `Channel` + `receiveAsFlow` (ENC-899).
 * `SharedFlow` and `MutableSharedFlow` drop or replay events and are
 * forbidden in ViewModels. Zero allowlist. `StateFlow` is not a SharedFlow.
 */
class ForbiddenSharedFlowForEvents(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "ViewModels must not use SharedFlow or MutableSharedFlow. " +
                    "Emit one-shot events with Channel(BUFFERED) and receiveAsFlow().",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val file = importDirective.containingKtFile
        val path = file.virtualFilePath ?: return
        if (!EnclavePathFilters.isProductionMain(path)) return
        if (file.collectDescendantsOfType<KtClass>().none { isEventViewModel(it) }) return
        val resolved = ImportDirectiveResolution.resolve(importDirective) ?: return
        if (resolved.isAllUnder) return
        val simple = resolved.fqName.substringAfterLast('.')
        if (simple !in BANNED_TYPES && resolved.fqName != AS_SHARED_FLOW) return
        report(importDirective, simple)
    }

    override fun visitTypeReference(typeReference: KtTypeReference) {
        super.visitTypeReference(typeReference)
        if (!insideEventViewModel(typeReference)) return
        val matched = DomainTypeReference.firstMatchingSimpleName(typeReference.text, BANNED_TYPES) ?: return
        val coveredByChild =
            typeReference.collectDescendantsOfType<KtTypeReference>().any { child ->
                DomainTypeReference.firstMatchingSimpleName(child.text, BANNED_TYPES) != null
            }
        if (coveredByChild) return
        report(typeReference, matched)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!insideEventViewModel(expression)) return
        val name = expression.calleeExpression?.text?.substringBefore('<')?.trim()?.substringAfterLast('.') ?: return
        if (name != "MutableSharedFlow" && name != "asSharedFlow") return
        report(expression, name)
    }

    private fun insideEventViewModel(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        if (!EnclavePathFilters.isProductionMain(path)) return false
        return element.parentsViewModel()
    }

    private fun KtElement.parentsViewModel(): Boolean =
        parents.filterIsInstance<KtClass>().any { isEventViewModel(it) }

    private fun isEventViewModel(klass: KtClass): Boolean {
        if (klass.isInterface() || klass.isEnum() || klass.isAnnotation()) return false
        if (klass.name?.endsWith("ViewModel") == true) return true
        return ViewModelDetection.isConcreteViewModelClass(klass)
    }

    private fun report(
        element: KtElement,
        symbol: String,
    ) {
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(element),
                message =
                    "ViewModel must not use `$symbol`. " +
                        "Emit one-shot events with Channel(BUFFERED) and receiveAsFlow() (ENC-899).",
            ),
        )
    }

    companion object {
        const val RULE_ID = "ForbiddenSharedFlowForEvents"
        private val BANNED_TYPES = setOf("SharedFlow", "MutableSharedFlow")
        private const val AS_SHARED_FLOW = "kotlinx.coroutines.flow.asSharedFlow"
    }
}
