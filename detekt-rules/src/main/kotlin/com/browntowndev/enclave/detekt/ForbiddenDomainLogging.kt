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
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces CODE-STYLE-GOSPEL section 11 E1 (ENC-270): the domain module defines
 * no logging port, injects no logger, and imports no logging/telemetry library.
 * Logging lives in outer layers only (presentation, infrastructure, app shell).
 * Diagnostics travel as values in outcomes and are emitted once at the boundary.
 *
 * ENC-781: scope widened from `:core:domain` to also cover `:core:application`
 * — use cases return outcomes as values and must not emit logging/telemetry
 * either; the boundary records them.
 */
class ForbiddenDomainLogging(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDomainLogging",
            severity = Severity.CodeSmell,
            description =
                "Domain/application code must not depend on logging or telemetry emission. " +
                    "Return outcomes/diagnostics as values; the boundary records them.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isDomainMain(importDirective)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported.endsWith(".LoggingPort") ||
            imported.endsWith(".InternalTelemetryLogging") ||
            imported == "android.util.Log" ||
            imported.startsWith("timber.") ||
            imported.startsWith("org.slf4j") ||
            imported.startsWith("io.opentelemetry")
        ) {
            report(CodeSmell(issue, Entity.from(importDirective), "Domain/application main source must not import `$imported`. See CODE-STYLE-GOSPEL section 11 E1."))
        }
    }

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        if (!isDomainMain(klass)) return
        klass.primaryConstructor?.valueParameters?.forEach { parameter ->
            val typeText = parameter.typeReference?.text ?: return@forEach
            if (typeText.contains("LoggingPort")) {
                report(CodeSmell(issue, Entity.from(parameter), "Domain/application type `${klass.name}` must not take a `$typeText` parameter. Surface facts in outcome types instead."))
            }
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isDomainMain(expression)) return
        val callee = expression.calleeExpression?.text ?: return
        if (callee.startsWith("Log.") || callee.contains("android.util.Log")) {
            report(CodeSmell(issue, Entity.from(expression), "Domain/application code must not call `$callee`. Log at the boundary from outcome data."))
        }
    }

    private fun isDomainMain(element: org.jetbrains.kotlin.psi.KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        return EnclavePathFilters.isDomainOrApplicationMain(path)
    }
}
