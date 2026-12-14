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
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces the LoggingPort abstraction in main sources (ENC-777): production
 * code logs through the injected `LoggingPort`
 * (`com.browntowndev.enclave.core.logging.LoggingPort`) so messages pass the
 * production adapter's gating and PII scrubbing, instead of calling
 * `android.util.Log` directly. The only files allowed to touch
 * `android.util.Log` are the bootstrap adapters that legitimately wrap it:
 * `AndroidLoggingAdapter` (the production LoggingPort implementation) and
 * `GlobalErrorHandler` (its last-resort fallback runs before Hilt exists).
 * Matching is name-based (no type resolution), mirroring
 * [ForbiddenDomainLogging] and [ForbiddenSystemClockInCore].
 */
class ForbiddenDirectAndroidLog(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenDirectAndroidLog",
            severity = Severity.CodeSmell,
            description =
                "Main sources must not call android.util.Log directly. " +
                    "Inject LoggingPort and log through it instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isEnforcedMain(importDirective)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported == "android.util.Log" || imported.startsWith("android.util.Log.")) {
            report(
                CodeSmell(
                    issue,
                    Entity.from(importDirective),
                    "Main source must not import `$imported`. Inject LoggingPort and log through it (ENC-777).",
                ),
            )
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isEnforcedMain(expression)) return
        val callee = qualifiedCallee(expression) ?: return
        if (callee !in FORBIDDEN_CALLEES) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden direct `$callee` call in main source. Inject LoggingPort " +
                        "and use debug/info/warning/error with the same tag and message (ENC-777).",
            ),
        )
    }

    /**
     * The callee name with any dot-qualified receiver reattached: for
     * `Log.d(...)` the call's own callee text is just `d`, and the receiver
     * lives on the parent KtDotQualifiedExpression. Fully qualified
     * `android.util.Log.d(...)` resolves to receiver `android.util.Log`.
     */
    private fun qualifiedCallee(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression?.text?.trim() ?: return null
        val parent = expression.parent
        return if (parent is KtDotQualifiedExpression && parent.selectorExpression == expression) {
            "${parent.receiverExpression.text.trim()}.$callee"
        } else {
            callee
        }
    }

    private fun isEnforcedMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        if (!EnclavePathFilters.isMainSource(path)) return false
        return ALLOWLISTED_FILE_SUFFIXES.none { suffix -> path.endsWith(suffix, ignoreCase = true) }
    }

    private companion object {
        val ALLOWLISTED_FILE_SUFFIXES =
            listOf(
                "/AndroidLoggingAdapter.kt",
                "/GlobalErrorHandler.kt",
            )

        val FORBIDDEN_CALLEES =
            setOf("v", "d", "i", "w", "e", "wtf").flatMap { method ->
                listOf("Log.$method", "android.util.Log.$method")
            }.toSet()
    }
}
