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
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces CODE-STYLE-GOSPEL section 11 E1 (ENC-270, ENC-781, ENC-1283):
 * domain and application code must not depend on logging or telemetry SDKs.
 * `:core:domain` additionally bans `Telemetry` (`application.telemetry.Telemetry`);
 * `:core:application` owns that interface, so it bans `DebugLog` and loggers only.
 * Forbidden patterns are single-sourced in [TelemetryPolicyAllowlists].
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
        val path = importDirective.containingKtFile.virtualFilePath
        val isDomain = EnclavePathFilters.isDomainMain(path)
        val isApp = EnclavePathFilters.isApplicationClassMain(path)
        if (!isDomain && !isApp) return
        val imported = importDirective.importPath?.pathStr ?: return
        val forbiddenSuffixes =
            if (isDomain) {
                TelemetryPolicyAllowlists.DOMAIN_FORBIDDEN_IMPORT_SUFFIXES
            } else {
                TelemetryPolicyAllowlists.APPLICATION_FORBIDDEN_IMPORT_SUFFIXES
            }
        val matchesSuffix = forbiddenSuffixes.any { suffix -> imported.endsWith(suffix) }
        val matchesMemberOrWildcard =
            imported == "android.util.*" ||
                imported.startsWith("${TelemetryPolicyAllowlists.DEBUG_LOG_FQN}.") ||
                imported == "com.browntowndev.enclave.core.support.debuglog.*" ||
                (
                    isDomain &&
                        (
                            imported.startsWith("${TelemetryPolicyAllowlists.TELEMETRY_FACADE_FQN}.") ||
                                imported == "com.browntowndev.enclave.application.telemetry.*"
                        )
                )
        val matchesPrefix =
            TelemetryPolicyAllowlists.COMMON_FORBIDDEN_INNER_IMPORT_PREFIXES.any { prefix ->
                imported == prefix || imported.startsWith(prefix)
            }
        if (matchesSuffix || matchesMemberOrWildcard || matchesPrefix) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(importDirective),
                    "Domain/application main source must not import `$imported`. See contracts/TELEMETRY_POLICY.md.",
                ),
            )
        }
    }

    override fun visitClass(klass: KtClass) {
        super.visitClass(klass)
        val path = klass.containingKtFile.virtualFilePath
        val isDomain = EnclavePathFilters.isDomainMain(path)
        if (!isDomain && !EnclavePathFilters.isApplicationClassMain(path)) return
        klass.primaryConstructor?.valueParameters?.forEach { parameter ->
            val typeText = parameter.typeReference?.text ?: return@forEach
            val simpleName =
                typeText
                    .substringBefore('<')
                    .trim()
                    .trimEnd('?')
                    .trim()
                    .substringAfterLast('.')
            if (simpleName == "LoggingPort" || (isDomain && simpleName == "Telemetry")) {
                report(
                    CodeSmell(
                        issue,
                        Entity.from(parameter),
                        "Domain/application type `${klass.name}` must not take a `$typeText` parameter. Surface facts in outcome types instead.",
                    ),
                )
            }
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isDomainOrApplicationMain(expression)) return
        val qualified = expression.parent as? KtDotQualifiedExpression ?: return
        val receiver = qualified.receiverExpression.text
        val method = expression.calleeExpression?.text ?: return
        if (receiver in FORBIDDEN_RECEIVERS) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(expression),
                    "Domain/application code must not call `$receiver.$method`. Log at the boundary from outcome data.",
                ),
            )
        }
    }

    private fun isDomainOrApplicationMain(element: KtElement): Boolean =
        EnclavePathFilters.isDomainOrApplicationMain(element.containingKtFile.virtualFilePath)

    private companion object {
        val FORBIDDEN_RECEIVERS =
            setOf(
                "Log",
                TelemetryPolicyAllowlists.ANDROID_LOG,
                "DebugLog",
                TelemetryPolicyAllowlists.DEBUG_LOG_FQN,
            )
    }
}
