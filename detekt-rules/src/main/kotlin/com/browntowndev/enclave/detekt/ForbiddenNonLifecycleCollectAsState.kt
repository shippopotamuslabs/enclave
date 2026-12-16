package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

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

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = file.virtualFilePath ?: return
        if (!EnclavePathFilters.isPresentationComposeMain(path)) return
        val banned = collectAsStateNames(file)
        file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            val name = call.referencedCalleeName() ?: return@forEach
            if (name !in banned) return@forEach
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(call),
                    message =
                        "Use collectAsStateWithLifecycle() instead of collectAsState(). " +
                            "Collection must stop when the lifecycle stops (ENC-899).",
                ),
            )
        }
    }

    private fun collectAsStateNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = setOf(COLLECT_AS_STATE_FQ),
            defaultNames = setOf("collectAsState"),
            includeDefaultsUnconditionally = true,
        )

    companion object {
        const val RULE_ID = "ForbiddenNonLifecycleCollectAsState"
        private const val COLLECT_AS_STATE_FQ = "androidx.compose.runtime.collectAsState"
    }
}
