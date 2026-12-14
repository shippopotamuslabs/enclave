package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression

/**
 * ENC-782: enforces [contracts/UI_DESIGN_SPEC.md] typography/shape tokens in
 * feature and app sources (the same enforced scope as
 * [ForbiddenRawColorLiteralInFeatures], via [EnclavePathFilters]). Raw
 * `<number>.sp` literals bypass the spec type scale
 * (`EnclaveThemeAccessor.spec.typography.*`), and a hardcoded
 * `RoundedCornerShape(<number>.dp)` bypasses the spec shape scale
 * (`EnclaveThemeAccessor.shapes.*Corner`) — including the fully-qualified
 * `androidx.compose.foundation.shape.RoundedCornerShape(...)` callee form,
 * whose receiver is reattached from the parent dot-qualified expression.
 * Matching is syntax-only:
 * a numeric `.sp` receiver, or a `RoundedCornerShape` call carrying a
 * numeric `.dp` (or bare numeric) argument. Token arguments such as
 * `RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner)` are the
 * sanctioned form and are never flagged.
 *
 * The §4 locked input-bar files are exempt by file name: the chat input
 * bar's 16sp/22sp type and 28.dp corner are locked product specs that
 * change only via an explicit migration sub-issue.
 */
class ForbiddenRawTypographyAndShapeLiteralsInFeatures(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenRawTypographyAndShapeLiteralsInFeatures",
            severity = Severity.CodeSmell,
            description =
                "Feature and app modules must not use raw .sp literals or hardcoded " +
                    "RoundedCornerShape(<number>.dp). Use the EnclaveTheme typography and " +
                    "shape tokens from :core:presentation:ui/theme.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)

        if (!isEnforcedFeatureSource(expression.containingKtFile.virtualFilePath)) {
            return
        }
        if (expression.selectorExpression?.text != SP_SELECTOR) {
            return
        }
        val receiver = expression.receiverExpression as? KtConstantExpression ?: return
        if (!NUMERIC_LITERAL.matches(receiver.text)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Raw typography literal `${expression.text}` in feature source. Use a " +
                        "typography token (EnclaveThemeAccessor.spec.typography.*) — " +
                        "see contracts/UI_DESIGN_SPEC.md (ENC-782).",
            ),
        )
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)

        if (!isEnforcedFeatureSource(expression.containingKtFile.virtualFilePath)) {
            return
        }
        val callee = qualifiedCallee(expression)
        if (callee != ROUNDED_CORNER_SHAPE &&
            callee != ROUNDED_CORNER_SHAPE_FQ_NAME &&
            callee?.endsWith(ROUNDED_CORNER_SHAPE_QUALIFIED_SUFFIX) != true
        ) {
            return
        }
        val hasHardcodedCorner =
            expression.valueArguments.any { argument ->
                val argExpression = argument.getArgumentExpression()
                when (argExpression) {
                    is KtConstantExpression -> NUMERIC_LITERAL.matches(argExpression.text)
                    is KtDotQualifiedExpression ->
                        argExpression.selectorExpression?.text == DP_SELECTOR &&
                            (argExpression.receiverExpression as? KtConstantExpression)
                                ?.text
                                ?.let { NUMERIC_LITERAL.matches(it) } == true
                    else -> false
                }
            }
        if (!hasHardcodedCorner) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Hardcoded `RoundedCornerShape(...)` corner in feature source. Use a " +
                        "shape token (EnclaveThemeAccessor.shapes.*Corner / pillShape) — " +
                        "see contracts/UI_DESIGN_SPEC.md (ENC-782).",
            ),
        )
    }

    /**
     * The callee name with any dot-qualified receiver reattached: for
     * `androidx.compose.foundation.shape.RoundedCornerShape(...)` the
     * call's own callee text is just `RoundedCornerShape`, and the
     * receiver lives on the parent KtDotQualifiedExpression.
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

    private fun isEnforcedFeatureSource(path: String?): Boolean {
        if (path == null) {
            return false
        }
        if (LOCKED_INPUT_BAR_FILE_NAMES.any { name -> path.endsWith("/$name") }) {
            return false
        }
        return EnclavePathFilters.isEnforced(path)
    }

    companion object {
        private const val SP_SELECTOR = "sp"
        private const val DP_SELECTOR = "dp"
        private const val ROUNDED_CORNER_SHAPE = "RoundedCornerShape"
        private const val ROUNDED_CORNER_SHAPE_FQ_NAME = "androidx.compose.foundation.shape.RoundedCornerShape"
        private const val ROUNDED_CORNER_SHAPE_QUALIFIED_SUFFIX = ".RoundedCornerShape"

        private val NUMERIC_LITERAL = Regex("""\d+(\.\d+)?""")

        /** §4 locked input-bar files (UI_DESIGN_SPEC.md §4, ENC-782). */
        val LOCKED_INPUT_BAR_FILE_NAMES: Set<String> =
            setOf(
                "InputBar.kt",
                "UniversalInputBar.kt",
            )
    }
}
