package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces ARCHITECTURE_RULES wire-format ownership (ENC-710): adapters own
 * wire formats; `:core:application` returns plain typed values. JSON builder
 * entry points (`buildJsonObject`/`buildJsonArray`) belong in infrastructure
 * mappers, not use cases. The sanctioned domain exception (tool-parameter
 * encoding in `:core:domain`) is out of scope — this rule covers application
 * main sources only.
 */
class ForbiddenJsonEncodingInApplication(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenJsonEncodingInApplication",
            severity = Severity.CodeSmell,
            description =
                "Application code must not build JSON wire formats. " +
                    "Return typed outcomes; infrastructure adapters encode them.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isApplicationMain(importDirective)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported == "kotlinx.serialization.json.buildJsonObject" ||
            imported == "kotlinx.serialization.json.buildJsonArray"
        ) {
            report(CodeSmell(issue, Entity.from(importDirective), "Application main source must not import `$imported`. Encode wire formats in infrastructure; return typed values here. See contracts/ARCHITECTURE_RULES.md."))
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isApplicationMain(expression)) return
        val callee = expression.calleeExpression?.text?.trim() ?: return
        if (callee == "buildJsonObject" || callee.endsWith(".buildJsonObject") ||
            callee == "buildJsonArray" || callee.endsWith(".buildJsonArray")
        ) {
            report(CodeSmell(issue, Entity.from(expression), "Application code must not call `$callee`. Return a typed outcome and encode it in an infrastructure mapper instead."))
        }
    }

    private fun isApplicationMain(element: org.jetbrains.kotlin.psi.KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        return EnclavePathFilters.isApplicationMain(path)
    }
}
