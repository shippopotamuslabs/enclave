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
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * One-shot events stay on `Channel` + `receiveAsFlow` (ENC-899).
 * `SharedFlow` and `MutableSharedFlow` drop or replay events and are
 * forbidden in ViewModels, using the same ViewModel definition as the
 * other ViewModel rules. Zero allowlist. `StateFlow` is not a SharedFlow.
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

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = file.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforcedMain(path)) return
        val inScope = mutableMapOf<KtClass, Boolean>()
        if (file.collectDescendantsOfType<KtClass>().none(ViewModelDetection::isConcreteViewModelClass)) return
        val callNames = sharedFlowCallNames(file)
        file.importDirectives.forEach { directive ->
            val resolved = ImportDirectiveResolution.resolve(directive) ?: return@forEach
            if (resolved.isAllUnder) return@forEach
            val simple = resolved.fqName.substringAfterLast('.')
            if (simple !in BANNED_TYPES && resolved.fqName != AS_SHARED_FLOW) return@forEach
            report(directive, simple)
        }
        file.collectDescendantsOfType<KtTypeReference>().forEach { typeReference ->
            if (typeReference.parent is KtConstructorCalleeExpression) return@forEach
            if (ViewModelDetection.nearestAncestorClass(typeReference, inScope, ViewModelDetection::isConcreteViewModelClass) == null) {
                return@forEach
            }
            val matched = DomainTypeReference.firstMatchingSimpleName(typeReference.text, BANNED_TYPES) ?: return@forEach
            val coveredByChild =
                typeReference.collectDescendantsOfType<KtTypeReference>().any { child ->
                    child != typeReference &&
                        DomainTypeReference.firstMatchingSimpleName(child.text, BANNED_TYPES) != null
                }
            if (coveredByChild) return@forEach
            report(typeReference, matched)
        }
        file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            if (ViewModelDetection.nearestAncestorClass(call, inScope, ViewModelDetection::isConcreteViewModelClass) == null) {
                return@forEach
            }
            val name = call.referencedCalleeName() ?: return@forEach
            if (name !in callNames) return@forEach
            report(call, name)
        }
    }

    private fun sharedFlowCallNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = setOf(MUTABLE_SHARED_FLOW_FQ, AS_SHARED_FLOW),
            defaultNames = setOf("MutableSharedFlow", "asSharedFlow"),
            includeDefaultsUnconditionally = true,
        )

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
        private const val MUTABLE_SHARED_FLOW_FQ = "kotlinx.coroutines.flow.MutableSharedFlow"
        private const val AS_SHARED_FLOW = "kotlinx.coroutines.flow.asSharedFlow"
    }
}
