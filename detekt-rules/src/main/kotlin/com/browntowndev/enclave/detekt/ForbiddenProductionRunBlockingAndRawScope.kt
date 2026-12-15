package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnnotated
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * Enforces structured concurrency in production sources (ENC-780):
 * `runBlocking` blocks a thread on suspend work and a hand-built
 * `CoroutineScope(...)` detaches work from the caller's lifecycle, so
 * handwritten `src/main` code must launch work in a scope it is given
 * (an injected `@ApplicationScope` scope, `viewModelScope`, a service
 * scope provided by DI) instead of building its own.
 *
 * Sanctioned exceptions, all encoded here or at the site:
 * - `CoroutineScope(coroutineContext)` re-scopes the *caller's own*
 *   context inside a suspend function; it preserves structured
 *   concurrency and is never flagged.
 * - `CoroutineScope(...)` inside a `@Provides` function is a DI provider
 *   module constructing the scope it hands out (e.g. DataModule's
 *   `provideApplicationScope`); never flagged.
 * - `rememberCoroutineScope()` is a different callee (Compose-owned
 *   scope) and is never flagged.
 * - Genuine synchronous bridges over suspend APIs (ExoPlayer's
 *   `DataSource.open`, the LiteRT native tool callbacks, the committed
 *   prompt store's synchronous port) and legitimate long-lived scope
 *   owners (services and singletons with `SupervisorJob` scopes) keep
 *   their construction/call, marked at the site with a targeted
 *   `@Suppress("ForbiddenProductionRunBlockingAndRawScope")` plus a
 *   comment saying why. This rule honours that site suppression itself
 *   (an ancestor declaration carrying it), and
 *   [ForbiddenBlanketSuppression] path-exempts exactly those files so
 *   the suppression annotation is itself sanctioned. The `runBlocking`
 *   import is flagged only when no site in the file carries the
 *   suppression, because an import has no enclosing declaration a
 *   targeted suppression could attach to.
 *
 * Test sources are out of scope: tests may block and build scopes
 * freely. Matching is syntax-only (imports + call names), mirroring
 * [ForbiddenDirectAndroidLog].
 */
class ForbiddenProductionRunBlockingAndRawScope(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "Production code must not call runBlocking or construct a raw CoroutineScope. " +
                    "Launch in an injected or lifecycle-owned scope instead; genuine synchronous " +
                    "bridges and long-lived scope owners suppress this rule at the site with a reason.",
            debt = Debt.TEN_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        val path = importDirective.containingKtFile.virtualFilePath ?: return
        if (!isProductionMain(path)) return
        // Resolve via importedFqName first (alias-free), falling back to
        // the alias-stripped import path, so an aliased import such as
        // `import kotlinx.coroutines.runBlocking as rb` is still flagged
        // (same import-resolution hardening as the Dispatchers rule, ENC-780).
        val imported =
            importDirective.importedFqName?.asString()
                ?: importDirective.importPath?.pathStr?.substringBefore(" as ")?.trim()
                ?: return
        if (imported != RUN_BLOCKING_IMPORT && !imported.startsWith("$RUN_BLOCKING_IMPORT.")) return
        // An import has no enclosing declaration, so a file whose sites
        // are all sanctioned via targeted @Suppress keeps its import.
        if (fileHasSiteSuppression(importDirective.containingKtFile)) return
        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(importDirective),
                message =
                    "Production source must not import `$imported`. Blocking a thread on suspend " +
                        "work breaks structured concurrency (ENC-780); use an injected or " +
                        "lifecycle-owned scope, or suppress at the synchronous-bridge site with a reason.",
            ),
        )
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val path = expression.containingKtFile.virtualFilePath ?: return
        if (!isProductionMain(path)) return
        if (isSiteSuppressed(expression)) return
        val callee = qualifiedCallee(expression) ?: return
        when {
            callee == RUN_BLOCKING || callee == RUN_BLOCKING_FQ ->
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden `runBlocking` in production code. It blocks the calling thread " +
                                "on suspend work (ENC-780); launch in an injected or lifecycle-owned " +
                                "scope, or suppress at the synchronous-bridge site with a reason.",
                    ),
                )
            callee == COROUTINE_SCOPE || callee == COROUTINE_SCOPE_FQ -> {
                if (isRescopingCallersContext(expression)) return
                if (isInsideProvidesFunction(expression)) return
                report(
                    CodeSmell(
                        issue = issue,
                        entity = Entity.from(expression),
                        message =
                            "Forbidden raw `CoroutineScope(...)` construction in production code. It " +
                                "detaches work from the caller's lifecycle (ENC-780); use an injected " +
                                "@ApplicationScope or lifecycle-owned scope, or suppress at the " +
                                "long-lived scope-owner site with a reason.",
                    ),
                )
            }
        }
    }

    /**
     * `CoroutineScope(coroutineContext)` inside a suspend function
     * re-scopes the caller's own context: the new scope inherits the
     * caller's job and dispatcher, so structured concurrency is kept.
     */
    private fun isRescopingCallersContext(expression: KtCallExpression): Boolean {
        val arguments = expression.valueArguments
        return arguments.size == 1 &&
            arguments.single().getArgumentExpression()?.text?.trim() == CALLER_CONTEXT_ARGUMENT
    }

    /** DI provider modules construct the scopes they hand out. */
    private fun isInsideProvidesFunction(expression: KtCallExpression): Boolean =
        expression.parents.any { parent ->
            parent is KtFunction &&
                parent.annotationEntries.any { entry ->
                    entry.shortName?.asString() == PROVIDES_ANNOTATION
                }
        }

    /**
     * A targeted `@Suppress("ForbiddenProductionRunBlockingAndRawScope")`
     * on any enclosing declaration sanctions the site (the sanctioned
     * files are path-exempted in [ForbiddenBlanketSuppression]).
     */
    private fun isSiteSuppressed(expression: KtCallExpression): Boolean =
        expression.parents.any { parent ->
            (parent as? KtAnnotated)?.annotationEntries?.any { entry -> isRuleSuppression(entry) } == true
        }

    private fun fileHasSiteSuppression(file: KtFile): Boolean {
        var found = false
        file.accept(
            object : KtTreeVisitorVoid() {
                override fun visitAnnotationEntry(annotationEntry: KtAnnotationEntry) {
                    super.visitAnnotationEntry(annotationEntry)
                    if (isRuleSuppression(annotationEntry)) found = true
                }
            },
        )
        return found
    }

    private fun isRuleSuppression(entry: KtAnnotationEntry): Boolean {
        if (entry.shortName?.asString() != SUPPRESS_ANNOTATION) return false
        return entry.valueArguments.any { argument ->
            val text = argument.getArgumentExpression()?.text?.trim()?.trim('"') ?: return@any false
            text.substringAfterLast(':') == RULE_ID
        }
    }

    /**
     * The callee name with any dot-qualified receiver reattached (the
     * [ForbiddenSystemClockInCore] reconstruction): for
     * `kotlinx.coroutines.runBlocking { ... }` the call's own callee text
     * is just `runBlocking` and the receiver lives on the parent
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

    private fun isProductionMain(path: String): Boolean =
        EnclavePathFilters.isMainSource(path) && !TestPathFilters.isTestSource(path) &&
            !EnclavePathFilters.isDetektRulesSource(path)

    private companion object {
        const val RULE_ID = "ForbiddenProductionRunBlockingAndRawScope"
        const val RUN_BLOCKING = "runBlocking"
        const val RUN_BLOCKING_FQ = "kotlinx.coroutines.runBlocking"
        const val RUN_BLOCKING_IMPORT = "kotlinx.coroutines.runBlocking"
        const val COROUTINE_SCOPE = "CoroutineScope"
        const val COROUTINE_SCOPE_FQ = "kotlinx.coroutines.CoroutineScope"
        const val CALLER_CONTEXT_ARGUMENT = "coroutineContext"
        const val PROVIDES_ANNOTATION = "Provides"
        const val SUPPRESS_ANNOTATION = "Suppress"
    }
}
