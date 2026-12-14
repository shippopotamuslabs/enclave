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

/**
 * Enforces [contracts/UI_DESIGN_SPEC.md] §3 — semantic colors via EnclaveTheme, not hex literals
 * in feature/app UI code.
 */
class ForbiddenRawColorLiteralInFeatures(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenRawColorLiteralInFeatures",
            severity = Severity.CodeSmell,
            description =
                "Feature and app modules must not use raw Color(0x…) literals or named " +
                    "Color.* constants. Use EnclaveTheme.colors semantic roles from " +
                    ":core:presentation:ui/theme.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)

        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path)) {
            return
        }

        val callee = expression.calleeExpression?.text ?: return
        if (callee != "Color") {
            return
        }

        val firstArg = expression.valueArguments.firstOrNull()?.getArgumentExpression()?.text ?: return
        if (!HEX_LITERAL.matches(firstArg)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Raw color literal `$callee($firstArg)` in enforced module. " +
                        "Use EnclaveTheme.colors.* — see contracts/UI_DESIGN_SPEC.md §3.",
            ),
        )
    }

    /**
     * ENC-779: named `Color.<name>` constants bypass the hex-literal check
     * above while hard-coding the same chrome. The sanctioned media roles
     * (`mediaStage`/`onMedia` in the theme spec) carry the true black/white
     * values for fullscreen media surfaces, so feature code reads those
     * instead. `Color.Transparent` and `Color.Unspecified` stay allowed:
     * they are absence-of-color sentinels, not palette values.
     */
    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)

        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!EnclavePathFilters.isEnforced(path)) {
            return
        }
        // Screenshot fixtures are test sources: they pass literal colors as
        // inputs to the components under test (e.g. shimmer base/highlight).
        if (path.contains(SCREENSHOT_TEST_MARKER, ignoreCase = true)) {
            return
        }

        val selector = expression.selectorExpression?.text ?: return
        if (selector !in FORBIDDEN_NAMED_COLORS) {
            return
        }

        // Matches both the imported simple form (`Color.White`) and the
        // fully qualified form (`androidx.compose.ui.graphics.Color.White`).
        val receiver = expression.receiverExpression.text
        if (receiver != COLOR_RECEIVER && !receiver.endsWith(COLOR_RECEIVER_SUFFIX)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Named color literal `Color.$selector` in enforced module. " +
                        "Use EnclaveTheme.colors.* (mediaStage/onMedia for media surfaces) — " +
                        "see contracts/UI_DESIGN_SPEC.md §3.",
            ),
        )
    }

    companion object {
        private val HEX_LITERAL = Regex("""0[xX][0-9a-fA-F]{6,8}""")

        private const val COLOR_RECEIVER = "Color"
        private const val COLOR_RECEIVER_SUFFIX = ".Color"
        private const val SCREENSHOT_TEST_MARKER = "/screenshotTest/"

        /** Named `Color` constants banned in enforced modules (ENC-779). */
        val FORBIDDEN_NAMED_COLORS: Set<String> =
            setOf(
                "White",
                "Black",
                "Gray",
                "DarkGray",
                "LightGray",
                "Red",
                "Green",
                "Blue",
                "Yellow",
                "Cyan",
                "Magenta",
            )
    }
}
