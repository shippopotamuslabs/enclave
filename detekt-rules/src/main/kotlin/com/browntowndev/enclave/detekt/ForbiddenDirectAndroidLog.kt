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
import org.jetbrains.kotlin.psi.KtTypeAlias

/**
 * Enforces ENC-777 (hardened in ENC-1283): raw `android.util.Log` bypasses
 * `TelemetryPiiScrubber` and ENC-271's local-only contract. Allowlist is
 * single-sourced in [TelemetryPolicyAllowlists.ANDROID_LOG_ALLOWED_SUFFIXES].
 * Also catches wildcard `import android.util.*`, fully-qualified calls, and
 * `typealias` indirection.
 */
class ForbiddenDirectAndroidLog(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDirectAndroidLog",
            severity = Severity.CodeSmell,
            description =
                "Direct android.util.Log calls belong only inside the allowlisted " +
                    "boundary adapters (DebugLog and the temporary Slice 1 allowlist).",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath
        if (TestPathFilters.isTestSource(path)) return
        if (TelemetryPolicyAllowlists.isAndroidLogAllowed(path)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported == TelemetryPolicyAllowlists.ANDROID_LOG ||
            imported.startsWith("${TelemetryPolicyAllowlists.ANDROID_LOG}.") ||
            imported == "android.util.*"
        ) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(importDirective),
                    "Main source outside the allowlist must not import `$imported`. Log through DebugLog or LoggingPort instead. See contracts/TELEMETRY_POLICY.md.",
                ),
            )
        }
    }

    override fun visitTypeAlias(typeAlias: KtTypeAlias) {
        super.visitTypeAlias(typeAlias)
        val path = typeAlias.containingKtFile.virtualFilePath
        if (TestPathFilters.isTestSource(path)) return
        if (TelemetryPolicyAllowlists.isAndroidLogAllowed(path)) return
        val target = typeAlias.getTypeReference()?.text?.replace(WHITESPACE_REGEX, "") ?: return
        if (target == TelemetryPolicyAllowlists.ANDROID_LOG ||
            target.startsWith("${TelemetryPolicyAllowlists.ANDROID_LOG}.")
        ) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(typeAlias),
                    "Main source outside the allowlist must not alias `${TelemetryPolicyAllowlists.ANDROID_LOG}`. See contracts/TELEMETRY_POLICY.md.",
                ),
            )
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val path = expression.containingKtFile.virtualFilePath
        if (TestPathFilters.isTestSource(path)) return
        if (TelemetryPolicyAllowlists.isAndroidLogAllowed(path)) return
        val callee = androidLogCallee(expression) ?: return
        report(
            CodeSmell(
                issue,
                Entity.from(expression),
                "Main source outside the allowlist must not call `$callee`. Log through DebugLog or LoggingPort instead. See contracts/TELEMETRY_POLICY.md.",
            ),
        )
    }

    private fun androidLogCallee(expression: KtCallExpression): String? {
        val qualified = expression.parent as? KtDotQualifiedExpression ?: return null
        val receiver = qualified.receiverExpression.text
        val method = expression.calleeExpression?.text ?: return null
        if (receiver == "Log" || receiver == TelemetryPolicyAllowlists.ANDROID_LOG) {
            return if (method in LOG_METHODS) "$receiver.$method" else null
        }
        return null
    }

    private companion object {
        val LOG_METHODS = setOf("v", "d", "i", "w", "e", "wtf", "println")
        val WHITESPACE_REGEX = Regex("""\s+""")
    }
}
