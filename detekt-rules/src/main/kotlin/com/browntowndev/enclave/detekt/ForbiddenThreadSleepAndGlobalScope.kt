package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.psi.KtBlockExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtProperty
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
        val resolved = ImportDirectiveResolution.resolve(importDirective) ?: return
        val flagged =
            resolved.fqName == THREAD_SLEEP_FQ ||
                resolved.fqName == GLOBAL_SCOPE_FQ ||
                (resolved.fqName == THREAD_CLASS_FQ && resolved.isAllUnder)
        if (!flagged) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message = messageFor(if (resolved.fqName == GLOBAL_SCOPE_FQ) GLOBAL_SCOPE_FQ else THREAD_SLEEP_FQ),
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
        if (!isGlobalScopeReference(expression)) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message = messageFor(GLOBAL_SCOPE_FQ),
            ),
        )
    }

    private fun isThreadSleepCall(expression: KtCallExpression): Boolean {
        val file = expression.containingKtFile
        val calleeName = sleepCalleeName(expression) ?: return false
        val receiver = threadReceiverOf(expression)
        if (receiver != null) {
            return calleeName == SLEEP && receiver in threadReceiverNames(file)
        }
        return calleeName in sleepCalleeNames(file)
    }

    private fun sleepCalleeName(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression
        return when (callee) {
            is KtNameReferenceExpression -> callee.getReferencedName()
            is KtDotQualifiedExpression ->
                (callee.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
            else -> null
        }
    }

    private fun threadReceiverOf(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression
        if (callee is KtDotQualifiedExpression) {
            return callee.receiverExpression.text.filterNot { it.isWhitespace() }
        }
        val parent = expression.parent
        if (parent is KtDotQualifiedExpression && parent.selectorExpression == expression) {
            return parent.receiverExpression.text.filterNot { it.isWhitespace() }
        }
        return null
    }

    private fun sleepCalleeNames(file: KtFile): Set<String> =
        sleepCalleesByFile.getOrPut(file) {
            val names =
                ImportDirectiveResolution
                    .localCalleeNames(
                        file = file,
                        fqNames = setOf(THREAD_SLEEP_FQ),
                        defaultNames = setOf(SLEEP),
                        includeDefaultsUnconditionally = false,
                    ).toMutableSet()
            file.importDirectives.forEach { directive ->
                val resolved = ImportDirectiveResolution.resolve(directive) ?: return@forEach
                if (resolved.fqName == THREAD_CLASS_FQ && resolved.isAllUnder) {
                    names += SLEEP
                }
            }
            names
        }

    private fun threadReceiverNames(file: KtFile): Set<String> =
        threadReceiversByFile.getOrPut(file) {
            val names = mutableSetOf("Thread", "java.lang.Thread")
            file.importDirectives.forEach { directive ->
                val resolved = ImportDirectiveResolution.resolve(directive) ?: return@forEach
                if (resolved.fqName == THREAD_CLASS_FQ && !resolved.isAllUnder) {
                    names += resolved.localName
                }
            }
            names
        }

    private fun isGlobalScopeReference(expression: KtSimpleNameExpression): Boolean {
        if (expression.getReferencedName() != GLOBAL_SCOPE) return false
        if (expression.parents.any { it is KtImportDirective }) return false
        if (expression is KtNameReferenceExpression && isDeclarationName(expression)) return false
        val parent = expression.parent
        if (parent is KtDotQualifiedExpression && parent.selectorExpression == expression) {
            val receiver = parent.receiverExpression.text.filterNot { it.isWhitespace() }
            return receiver == "kotlinx.coroutines"
        }
        return !isShadowed(expression, GLOBAL_SCOPE)
    }

    private fun isShadowed(
        expression: KtSimpleNameExpression,
        name: String,
    ): Boolean {
        var current: PsiElement? = expression.parent
        while (current != null && current !is KtFile) {
            when (current) {
                is KtFunction -> {
                    if (current.valueParameters.any { it.name == name }) return true
                }
                is KtClassOrObject -> {
                    if (current.name == name) return true
                    if (current.primaryConstructor?.valueParameters?.any { it.name == name } == true) return true
                    if (current.declarations.any { it is KtProperty && it.name == name }) return true
                }
                is KtBlockExpression -> {
                    for (statement in current.statements) {
                        if (statement.textRange.startOffset >= expression.textRange.startOffset) break
                        if (statement is KtProperty && statement.name == name) return true
                        if (statement is KtNamedFunction && statement.name == name) return true
                    }
                }
            }
            current = current.parent
        }
        return false
    }

    private fun isDeclarationName(expression: KtNameReferenceExpression): Boolean {
        val parent = expression.parent
        return parent is KtNamedDeclaration && parent.nameIdentifier == expression
    }

    private fun isProduction(path: String?): Boolean {
        val normalized = path ?: return false
        return EnclavePathFilters.isProductionMain(normalized)
    }

    private fun messageFor(symbol: String): String =
        "Production source must not use `$symbol`. Thread.sleep blocks a thread and " +
            "GlobalScope has no caller to cancel it (ENC-900); wait with delay and launch " +
            "in a scope the caller owns."

    private val sleepCalleesByFile = mutableMapOf<KtFile, Set<String>>()
    private val threadReceiversByFile = mutableMapOf<KtFile, Set<String>>()

    companion object {
        const val RULE_ID = "ForbiddenThreadSleepAndGlobalScope"
        private const val SLEEP = "sleep"
        private const val GLOBAL_SCOPE = "GlobalScope"
        private const val THREAD_CLASS_FQ = "java.lang.Thread"
        private const val THREAD_SLEEP_FQ = "java.lang.Thread.sleep"
        private const val GLOBAL_SCOPE_FQ = "kotlinx.coroutines.GlobalScope"
    }
}
