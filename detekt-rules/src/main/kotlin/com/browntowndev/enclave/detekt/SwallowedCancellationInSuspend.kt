package com.browntowndev.enclave.detekt

import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtCatchClause
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtIsExpression
import org.jetbrains.kotlin.psi.KtLambdaArgument
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtThrowExpression
import org.jetbrains.kotlin.psi.KtTryExpression
import org.jetbrains.kotlin.psi.KtValueArgument
import org.jetbrains.kotlin.psi.KtValueArgumentList

/**
 * Enforces the cancellation contract (contracts/gospel/engineering/failures.md,
 * ENC-775): caller cancellation propagates unchanged, with no failure result
 * and no retry. Bare `runCatching` and broad `catch (Exception)` /
 * `catch (Throwable)` clauses inside suspending code swallow
 * `CancellationException` into ordinary failure results or defaults, so a
 * cancelled coroutine keeps running instead of stopping.
 *
 * Flagged, syntax-only (no type resolution):
 * - `runCatching` calls (bare or `Result.runCatching`) lexically inside a
 *   `suspend fun` body or inside a `launch {}` / `async {}` lambda.
 * - `catch` clauses typed `Exception` or `Throwable` in those contexts whose
 *   handling does not rethrow cancellation: neither a sibling
 *   `catch (e: CancellationException) { throw e }` on the same `try`, nor an
 *   `if (e is CancellationException) throw e` guard in the catch body.
 *
 * Not flagged: specific-type catches (`IOException` and friends),
 * non-suspend contexts, `suspendRunCatching` calls, and broad catches that
 * already rethrow cancellation in one of the two shapes above. Test sources
 * are skipped.
 *
 * Limits: matching is by simple callee/type name, so a locally defined
 * `runCatching` or `launch` shadows the stdlib/coroutines meaning (false
 * positive), while aliased imports, function references (`::runCatching`),
 * `flow {}`/`withContext {}` builders, and rethrow shapes other than the
 * sibling-catch and `is`-guard forms above are not recognised (false
 * negative). `suspend` lambda literals are detected by their leading
 * keyword text.
 */
class SwallowedCancellationInSuspend(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "SwallowedCancellationInSuspend",
            severity = Severity.CodeSmell,
            description =
                "Suspending code must not swallow CancellationException into a " +
                    "failure result or default. Use suspendRunCatching or rethrow " +
                    "CancellationException before a broad catch.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (isTestSource(expression)) return
        val callee = expression.calleeExpression?.text?.trim() ?: return
        if (callee.substringAfterLast('.') != "runCatching") return
        if (!isInSuspendContext(expression)) return
        report(
            CodeSmell(
                issue,
                Entity.from(expression),
                "Do not use `runCatching` in suspending code: it swallows " +
                    "CancellationException into Result.failure. Use " +
                    "`suspendRunCatching` or an explicit try/catch that " +
                    "rethrows CancellationException.",
            ),
        )
    }

    override fun visitTryExpression(expression: KtTryExpression) {
        super.visitTryExpression(expression)
        expression.catchClauses.forEach { checkCatchClause(it, expression.catchClauses) }
    }

    private fun checkCatchClause(
        catchClause: KtCatchClause,
        siblings: List<KtCatchClause>,
    ) {
        if (isTestSource(catchClause)) return
        val param = catchClause.catchParameter ?: return
        val typeName = param.typeReference?.text?.trim()?.substringAfterLast('.') ?: return
        if (typeName != "Exception" && typeName != "Throwable") return
        if (!isInSuspendContext(catchClause)) return
        if (rethrownCancellation(catchClause, siblings)) return
        report(
            CodeSmell(
                issue,
                Entity.from(catchClause),
                "Broad `catch ($typeName)` in suspending code swallows " +
                    "CancellationException. Rethrow it first: add " +
                    "`catch (e: CancellationException) { throw e }` before " +
                    "this clause, or guard with " +
                    "`if (e is CancellationException) throw e`.",
            ),
        )
    }

    /**
     * The nearest enclosing executable boundary decides: a `suspend fun`
     * (or `launch`/`async` lambda) counts as suspending; a non-suspend
     * function or a plain lambda stops the search as non-suspending, so a
     * sync lambda nested in a `suspend fun` is not flagged.
     */
    private fun isInSuspendContext(element: PsiElement): Boolean {
        var current: PsiElement? = element.parent
        while (current != null && current !is org.jetbrains.kotlin.psi.KtFile) {
            when (current) {
                // KtFunctionLiteral is a KtFunction but only the body of its
                // enclosing KtLambdaExpression, which decides below.
                is org.jetbrains.kotlin.psi.KtFunctionLiteral -> Unit
                is KtFunction -> return current.modifierList?.hasModifier(KtTokens.SUSPEND_KEYWORD) == true
                is KtLambdaExpression -> return isLaunchOrAsyncLambda(current) || isSuspendLambda(current)
                is org.jetbrains.kotlin.psi.KtClassOrObject -> return false
            }
            current = current.parent
        }
        return false
    }

    private fun isLaunchOrAsyncLambda(lambda: KtLambdaExpression): Boolean {
        var node: PsiElement? = lambda.parent
        repeat(3) {
            if (node is KtLambdaArgument || node is KtValueArgument || node is KtValueArgumentList) {
                node = node.parent
            }
        }
        val call = node as? KtCallExpression ?: return false
        val callee = call.calleeExpression?.text?.trim() ?: return false
        val name = callee.substringAfterLast('.')
        return name == "launch" || name == "async"
    }

    private fun isSuspendLambda(lambda: KtLambdaExpression): Boolean = lambda.text.trimStart().startsWith("suspend")

    private fun rethrownCancellation(
        catchClause: KtCatchClause,
        siblings: List<KtCatchClause>,
    ): Boolean {
        val paramName = catchClause.catchParameter?.name
        // Sibling `catch (e: CancellationException) { throw e }` on same try.
        val hasRethrowingSibling =
            siblings.any { sibling ->
                sibling != catchClause &&
                    sibling.catchParameter?.typeReference?.text?.trim()?.substringAfterLast('.') ==
                    "CancellationException" &&
                    bodyThrows(sibling, sibling.catchParameter?.name)
                }
        if (hasRethrowingSibling) return true
        // `if (e is CancellationException) throw e` guard in this catch body.
        if (paramName == null) return false
        val hasIsCheck =
            descendants(catchClause).any { node ->
                node is KtIsExpression &&
                    !node.isNegated &&
                    node.leftHandSide.text.trim() == paramName &&
                    node.typeReference?.text?.trim()?.substringAfterLast('.') == "CancellationException"
            }
        return hasIsCheck && bodyThrows(catchClause, paramName)
    }

    private fun bodyThrows(
        clause: KtCatchClause,
        paramName: String?,
    ): Boolean =
        descendants(clause).any { node ->
            node is KtThrowExpression &&
                (
                    node.thrownExpression == null ||
                        (paramName != null && node.thrownExpression?.text?.trim() == paramName)
                    )
        }

    private fun descendants(root: PsiElement): List<PsiElement> {
        val result = mutableListOf<PsiElement>()
        fun walk(element: PsiElement) {
            for (child in element.children) {
                result.add(child)
                walk(child)
            }
        }
        walk(root)
        return result
    }

    private fun isTestSource(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath
        return path.contains("/src/test/") ||
            path.contains("/src/androidTest/") ||
            path.contains("/detekt-rules/")
    }
}
