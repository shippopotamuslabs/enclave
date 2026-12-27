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

/**
 * Enforces deterministic time in the core layers (ENC-776): `:core:domain`,
 * `:core:application`, and `:core:telemetry-gate` (ENC-1173) must not read
 * the system clock directly.
 * `System.currentTimeMillis()`, `Instant.now()`, and `LocalDateTime.now()`
 * make logic untestable and non-replayable; inject the domain
 * `Clock` abstraction (`com.browntowndev.enclave.domain.util.Clock`,
 * production binding `SystemClock`) through the constructor instead and
 * derive `Instant`/`LocalDateTime` values from `clock.currentTimeMillis()`.
 * The `Clock.kt` definition file itself is exempt — it is where the
 * sanctioned `SystemClock` implementation lives. Matching is name-based
 * (no type resolution), mirroring [ForbiddenJsonEncodingInApplication].
 */
class ForbiddenSystemClockInCore(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenSystemClockInCore",
            severity = Severity.CodeSmell,
            description =
                "Core domain/application code must not read the system clock directly. " +
                    "Inject the domain Clock abstraction and call clock.currentTimeMillis().",
            debt = Debt.FIVE_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isCoreMain(expression)) return
        val callee = qualifiedCallee(expression) ?: return
        if (callee !in FORBIDDEN_CALLEES) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden `$callee` in core code. Inject the domain Clock abstraction " +
                        "and use clock.currentTimeMillis() (deriving Instant/LocalDateTime from it) instead.",
            ),
        )
    }

    /**
     * The callee name with any dot-qualified receiver reattached: for
     * `System.currentTimeMillis()` the call's own callee text is just
     * `currentTimeMillis`, and the receiver lives on the parent
     * KtDotQualifiedExpression.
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

    private fun isCoreMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        if (path.endsWith("/Clock.kt", ignoreCase = true)) return false
        return EnclavePathFilters.isDomainOrApplicationMain(path)
    }

    private companion object {
        val FORBIDDEN_CALLEES =
            setOf(
                "System.currentTimeMillis",
                "Instant.now",
                "java.time.Instant.now",
                "LocalDateTime.now",
                "java.time.LocalDateTime.now",
            )
    }
}
