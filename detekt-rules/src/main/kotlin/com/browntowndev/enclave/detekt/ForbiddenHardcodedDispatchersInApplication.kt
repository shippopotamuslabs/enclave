package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces injectable dispatchers in the inner layers (ENC-780):
 * `:core:domain` and `:core:application` must not hardcode
 * `Dispatchers.IO` / `Dispatchers.Default` / `Dispatchers.Main` /
 * `Dispatchers.Unconfined`. A hardcoded dispatcher makes a use case
 * untestable on a test scheduler and hides the threading decision from
 * the composition root; inject a `CoroutineDispatcher` through the
 * constructor instead (the unqualified binding is
 * `LlamaDispatchersModule.provideIoDispatcher`, i.e. `Dispatchers.IO`;
 * a `Dispatchers.Default` consumer takes the `@DefaultDispatcher`
 * qualified binding), exactly as `DirectChatInferenceExecutor` already
 * receives its `ioDispatcher`. Scope mirrors
 * [ForbiddenSystemClockInCore]: domain + application main sources only;
 * infrastructure, features, and the app shell own their threading and
 * are out of scope, as are test sources. Matching is syntax-only
 * (dot-qualified references and member imports), mirroring the sibling
 * rules in this set.
 */
class ForbiddenHardcodedDispatchersInApplication(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenHardcodedDispatchersInApplication",
            severity = Severity.CodeSmell,
            description =
                "Domain/application code must not reference Dispatchers.IO, Dispatchers.Default, " +
                    "Dispatchers.Main, or Dispatchers.Unconfined. Inject a CoroutineDispatcher " +
                    "through the constructor instead.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isDomainOrApplicationMain(importDirective)) return
        val imported = importDirective.importPath?.pathStr ?: return
        val member = imported.substringAfterLast('.')
        if ((imported == "$DISPATCHERS_FQ.$member" || imported.startsWith("$DISPATCHERS_FQ.")) &&
            member in FORBIDDEN_DISPATCHERS
        ) {
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(importDirective),
                    message =
                        "Forbidden hardcoded dispatcher import `$imported` in domain/application " +
                            "code. Inject a CoroutineDispatcher through the constructor (ENC-780).",
                ),
            )
        }
    }

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        if (!isDomainOrApplicationMain(expression)) return
        val receiver = expression.receiverExpression.text.trim()
        if (receiver != DISPATCHERS_SIMPLE_NAME && receiver != DISPATCHERS_FQ) return
        val selector = expression.selectorExpression?.text?.trim() ?: return
        if (selector !in FORBIDDEN_DISPATCHERS) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Forbidden hardcoded `Dispatchers.$selector` in domain/application code. " +
                        "Inject a CoroutineDispatcher through the constructor (ENC-780).",
            ),
        )
    }

    private fun isDomainOrApplicationMain(element: KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        return EnclavePathFilters.isDomainOrApplicationMain(path)
    }

    private companion object {
        const val DISPATCHERS_SIMPLE_NAME = "Dispatchers"
        const val DISPATCHERS_FQ = "kotlinx.coroutines.Dispatchers"

        val FORBIDDEN_DISPATCHERS = setOf("IO", "Default", "Main", "Unconfined")
    }
}
