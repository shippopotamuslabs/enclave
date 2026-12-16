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
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.parents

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
            if (!isCombineCall(call, combineNames)) return@forEach
            val owner = nearestViewModel(call, viewModels) ?: return@forEach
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

    private fun combineCalleeNames(file: KtFile): Set<String> {
        val names = mutableSetOf("combine")
        file.importDirectives.forEach { directive ->
            val resolved = ImportDirectiveResolution.resolve(directive) ?: return@forEach
            if (resolved.fqName != FLOW_COMBINE_FQ) return@forEach
            names += resolved.localName
        }
        return names
    }

    private fun isCombineCall(
        call: KtCallExpression,
        combineNames: Set<String>,
    ): Boolean {
        val callee = call.calleeExpression as? KtNameReferenceExpression ?: return false
        return callee.getReferencedName() in combineNames
    }

    private fun nearestViewModel(
        call: KtCallExpression,
        viewModels: MutableMap<KtClass, Boolean>,
    ): KtClass? =
        call.parents.filterIsInstance<KtClass>().firstOrNull { candidate ->
            viewModels.getOrPut(candidate) { isViewModel(candidate) }
        }

    private fun isViewModel(klass: KtClass): Boolean {
        if (klass.isInterface() || klass.isEnum() || klass.isAnnotation()) return false
        return ViewModelDetection.isViewModelClass(klass)
    }

    companion object {
        const val RULE_ID = "ForbiddenCombinePyramidInViewModel"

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
