package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression

/**
 * Compose must collect with the lifecycle (ENC-899). `collectAsState()`
 * keeps collecting after the screen stops. `collectAsStateWithLifecycle()`
 * is the call. Zero allowlist. Test sources are out of scope.
 */
class ForbiddenNonLifecycleCollectAsState(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Use collectAsStateWithLifecycle() instead of collectAsState() in app, feature, " +
                    "and core presentation UI sources.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!isCollectScope(path)) return
        if (simpleCallee(expression) != "collectAsState") return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Use collectAsStateWithLifecycle() instead of collectAsState(). " +
                        "Collection must stop when the lifecycle stops (ENC-899).",
            ),
        )
    }

    private fun simpleCallee(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression?.text ?: return null
        return callee.substringBefore('<').trim().substringAfterLast('.')
    }

    private fun isCollectScope(path: String): Boolean {
        if (!EnclavePathFilters.isMainSource(path) || TestPathFilters.isTestSource(path)) return false
        val normalized = path.replace('\\', '/')
        return normalized.contains("/app/src/main/") ||
            (normalized.contains("/feature/") && normalized.contains("/src/main/")) ||
            normalized.contains("/core/presentation/ui/src/main/")
    }

    companion object {
        const val RULE_ID = "ForbiddenNonLifecycleCollectAsState"
    }
}
