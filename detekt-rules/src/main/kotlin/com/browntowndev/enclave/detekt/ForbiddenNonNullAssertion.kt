package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtPostfixExpression

/**
 * Enforces null-safety discipline (ENC-776): the non-null assertion operator
 * `!!` turns a recoverable absence into an untyped NullPointerException and
 * hides the failure site from callers. Handwritten main sources must handle
 * absence explicitly instead — smart-cast a local val, `requireNotNull` /
 * `checkNotNull` with a message, `?: error(...)`, or an early return.
 * Generated UniFFI bindings are excluded from the Detekt task itself
 * (see the root build script), so this rule only ever sees handwritten code.
 * Test sources are out of scope: tests may assert on fixtures directly.
 */
class ForbiddenNonNullAssertion(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenNonNullAssertion",
            severity = Severity.CodeSmell,
            description =
                "Do not use the non-null assertion operator `!!`. Handle absence explicitly: " +
                    "smart-cast a local val, requireNotNull/checkNotNull with a message, " +
                    "`?: error(...)`, or return early.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitPostfixExpression(expression: KtPostfixExpression) {
        super.visitPostfixExpression(expression)
        if (expression.operationToken != KtTokens.EXCLEXCL) return
        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!isHandwrittenMain(path)) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden `!!` non-null assertion. Handle the null case explicitly " +
                        "(local val smart-cast, requireNotNull with a message, `?: error(...)`, or early return).",
            ),
        )
    }

    private fun isHandwrittenMain(path: String): Boolean =
        path.contains("/src/main/", ignoreCase = true) && !TestPathFilters.isTestSource(path)
}
