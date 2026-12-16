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
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Enforces `android/presentation.md` (ENC-897): combine upstream flows in
 * one application read model. A ViewModel may call `combine` at most
 * [MAX_COMBINE_CALLS] times, including an import alias of
 * `kotlinx.coroutines.flow.combine` and nested `combine(combine(...))` calls.
 *
 * [ALLOWED_FILE_SUFFIXES] is the exact shrinking debt list. Do not add a
 * file to hide a new violation.
 */
class ForbiddenCombinePyramidInViewModel(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "ViewModels must combine upstream flows in one application read model. " +
                    "A ViewModel may call combine at most $MAX_COMBINE_CALLS times.",
            debt = Debt.TWENTY_MINS,
        )

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = file.virtualFilePath
        if (!EnclavePathFilters.isEnforcedMain(path)) return
        if (EnclavePathFilters.isAllowlistedFile(path, ALLOWED_FILE_SUFFIXES)) return

        val combineNames = combineCalleeNames(file)
        val viewModels = mutableMapOf<KtClass, Boolean>()
        val callsByOwner = linkedMapOf<KtClass, MutableList<KtCallExpression>>()
        file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            if (!isFlowCombineCall(call, combineNames)) return@forEach
            val owner =
                ViewModelDetection.nearestAncestorClass(
                    call,
                    viewModels,
                    ViewModelDetection::isConcreteViewModelClass,
                ) ?: return@forEach
            callsByOwner.getOrPut(owner) { mutableListOf() }.add(call)
        }
        callsByOwner.forEach { (klass, calls) ->
            if (calls.size <= MAX_COMBINE_CALLS) return@forEach
            val className = klass.name ?: "anonymous"
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(calls[MAX_COMBINE_CALLS]),
                    message =
                        "Forbidden combine pyramid in `$className`: ${calls.size} `combine` calls " +
                            "(max $MAX_COMBINE_CALLS). Combine upstream flows in one application read model.",
                ),
            )
        }
    }

    private fun combineCalleeNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = setOf(FLOW_COMBINE_FQ),
            defaultNames = setOf("combine"),
            includeDefaultsUnconditionally = false,
        )

    private fun isFlowCombineCall(
        call: KtCallExpression,
        combineNames: Set<String>,
    ): Boolean {
        if (isFullyQualifiedFlowCombine(call)) return true
        val callee = call.calleeExpression as? KtNameReferenceExpression ?: return false
        return callee.getReferencedName() in combineNames
    }

    private fun isFullyQualifiedFlowCombine(call: KtCallExpression): Boolean {
        val callee = call.calleeExpression
        if (callee is KtDotQualifiedExpression || callee is KtSafeQualifiedExpression) {
            val selector =
                when (callee) {
                    is KtDotQualifiedExpression -> callee.selectorExpression
                    is KtSafeQualifiedExpression -> callee.selectorExpression
                    else -> null
                }
            val name = (selector as? KtNameReferenceExpression)?.getReferencedName()
            val receiver =
                when (callee) {
                    is KtDotQualifiedExpression -> callee.receiverExpression
                    is KtSafeQualifiedExpression -> callee.receiverExpression
                    else -> null
                }
            if (name == "combine" && receiver?.text?.filterNot { it.isWhitespace() } == FLOW_PACKAGE_FQ) {
                return true
            }
        }
        val parent = call.parent
        val receiver =
            when {
                parent is KtDotQualifiedExpression && parent.selectorExpression == call -> parent.receiverExpression
                parent is KtSafeQualifiedExpression && parent.selectorExpression == call -> parent.receiverExpression
                else -> null
            } ?: return false
        val calleeName = (call.calleeExpression as? KtNameReferenceExpression)?.getReferencedName()
        return calleeName == "combine" && receiver.text.filterNot { it.isWhitespace() } == FLOW_PACKAGE_FQ
    }

    companion object {
        const val RULE_ID = "ForbiddenCombinePyramidInViewModel"

        private const val FLOW_PACKAGE_FQ = "kotlinx.coroutines.flow"
        private const val FLOW_COMBINE_FQ = "kotlinx.coroutines.flow.combine"
        private const val MAX_COMBINE_CALLS = 3

        /**
         * Pre-existing combine pyramids on `main`.
         * ChatViewModel has 10 calls; MultimodalViewModel has 15.
         * Do not grow this set.
         */
        private val ALLOWED_FILE_SUFFIXES =
            setOf(
                "/feature/chat/ChatViewModel.kt",
                "/feature/studio/MultimodalViewModel.kt",
            )
    }
}
