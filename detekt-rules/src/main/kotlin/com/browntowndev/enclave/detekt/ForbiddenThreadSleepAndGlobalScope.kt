package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Blocks thread-blocking sleep and unstructured [kotlinx.coroutines.GlobalScope]
 * in production sources (ENC-900). `Thread.sleep` parks a thread, including a
 * coroutine dispatcher thread, and `GlobalScope` launches work with no caller
 * to cancel it. Retry and other waits use suspending `delay`; work launches
 * in a scope the caller owns. Zero allowlist: the two live `Thread.sleep`
 * sites were the fal retry backoffs, replaced in the same change. Test sources
 * stay out of scope. A string or comment that mentions the name is not a use.
 */
class ForbiddenThreadSleepAndGlobalScope(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Production code must not call Thread.sleep or reference GlobalScope. " +
                    "Wait with suspending delay and launch in a caller-owned scope.",
            debt = Debt.TEN_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isProduction(importDirective.containingKtFile.virtualFilePath)) return
        val imported = importedName(importDirective) ?: return
        if (imported != THREAD_SLEEP_FQ && imported != GLOBAL_SCOPE_FQ) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message = messageFor(imported),
            ),
        )
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isProduction(expression.containingKtFile.virtualFilePath)) return
        if (!isThreadSleepCall(expression)) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message = messageFor(THREAD_SLEEP_FQ),
            ),
        )
    }

    override fun visitSimpleNameExpression(expression: KtSimpleNameExpression) {
        super.visitSimpleNameExpression(expression)
        if (!isProduction(expression.containingKtFile.virtualFilePath)) return
        if (expression.getReferencedName() != GLOBAL_SCOPE) return
        if (expression.parents.any { it is KtImportDirective }) return
        if (expression is KtNameReferenceExpression && isDeclarationName(expression)) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message = messageFor(GLOBAL_SCOPE_FQ),
            ),
        )
    }

    private fun isThreadSleepCall(expression: KtCallExpression): Boolean {
        val dottedCallee = expression.calleeExpression as? KtDotQualifiedExpression
        if (dottedCallee != null) {
            val selector = dottedCallee.selectorExpression as? KtNameReferenceExpression ?: return false
            if (selector.getReferencedName() != SLEEP) return false
            val receiver = dottedCallee.receiverExpression.text.filterNot { it.isWhitespace() }
            return receiver == "Thread" || receiver == "java.lang.Thread"
        }
        val callee = expression.calleeExpression as? KtNameReferenceExpression ?: return false
        if (callee.getReferencedName() != SLEEP && !sleepCalleeNames(expression).contains(callee.getReferencedName())) {
            return false
        }
        val parent = expression.parent
        if (parent is KtDotQualifiedExpression && parent.selectorExpression == expression) {
            val receiver = parent.receiverExpression.text.filterNot { it.isWhitespace() }
            if (receiver == "Thread" || receiver == "java.lang.Thread") return true
            return false
        }
        return sleepCalleeNames(expression).contains(callee.getReferencedName())
    }

    private fun sleepCalleeNames(expression: KtCallExpression): Set<String> =
        expression.containingKtFile.importDirectives.mapNotNull { directive ->
            if (importedName(directive) != THREAD_SLEEP_FQ) return@mapNotNull null
            directive.aliasName ?: SLEEP
        }.toSet()

    private fun importedName(importDirective: KtImportDirective): String? =
        importDirective.importedFqName?.asString()
            ?: importDirective.importPath?.pathStr?.substringBefore(" as ")?.trim()

    private fun isDeclarationName(expression: KtNameReferenceExpression): Boolean {
        val parent = expression.parent
        return parent is KtNamedDeclaration && parent.nameIdentifier == expression
    }

    private fun isProduction(path: String?): Boolean {
        val normalized = path ?: return false
        return EnclavePathFilters.isMainSource(normalized) &&
            !TestPathFilters.isTestSource(normalized) &&
            !EnclavePathFilters.isDetektRulesSource(normalized)
    }

    private fun messageFor(symbol: String): String =
        "Production source must not use `$symbol`. Thread.sleep blocks a thread and " +
            "GlobalScope has no caller to cancel it (ENC-900); wait with delay and launch " +
            "in a scope the caller owns."

    companion object {
        const val RULE_ID = "ForbiddenThreadSleepAndGlobalScope"
        private const val SLEEP = "sleep"
        private const val GLOBAL_SCOPE = "GlobalScope"
        private const val THREAD_SLEEP_FQ = "java.lang.Thread.sleep"
        private const val GLOBAL_SCOPE_FQ = "kotlinx.coroutines.GlobalScope"
    }
}
