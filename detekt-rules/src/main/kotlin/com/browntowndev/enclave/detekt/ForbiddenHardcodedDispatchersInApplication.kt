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
        val imported = importedFqName(importDirective) ?: return
        if (imported in FORBIDDEN_DISPATCHER_IMPORTS) {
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

    /**
     * Resolves the imported fully-qualified name from the directive's
     * PSI, independent of any single accessor: `importedFqName` (the
     * accessor [KotlinxJsonImports] already relies on; it excludes any
     * `as` alias), the import path's FqName, the alias-stripped import
     * path string, and finally the imported reference's own text. A
     * member import such as `import kotlinx.coroutines.Dispatchers.IO`
     * (or its aliased form `... as IoDispatcher`) must resolve to
     * `kotlinx.coroutines.Dispatchers.IO` through at least one of them;
     * relying on `importPath.pathStr` alone missed that member-import
     * form (ENC-780).
     */
    private fun importedFqName(importDirective: KtImportDirective): String? {
        importDirective.importedFqName?.asString()?.let { return it }
        importDirective.importPath?.fqName?.asString()?.let { return it }
        importDirective.importPath?.pathStr?.let { return stripImportDecorations(it) }
        importDirective.importedReference?.text?.trim()?.let { return it }
        val text = importDirective.text.trim()
        return if (text.startsWith(IMPORT_KEYWORD)) {
            stripImportDecorations(text.removePrefix(IMPORT_KEYWORD).trim())
        } else {
            null
        }
    }

    /** Drops an `as` alias and a trailing wildcard from an import string. */
    private fun stripImportDecorations(raw: String): String =
        raw.substringBefore(ALIAS_SEPARATOR).trim().removeSuffix(WILDCARD_SUFFIX).trim()

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        if (!isDomainOrApplicationMain(expression)) return
        // An import directive's own reference (e.g. the `Dispatchers.IO`
        // inside `import kotlinx.coroutines.Dispatchers.IO`) is reported
        // once by visitImportDirective; do not double-report it here.
        var ancestor = expression.parent
        while (ancestor != null) {
            if (ancestor is KtImportDirective) return
            ancestor = ancestor.parent
        }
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
        const val IMPORT_KEYWORD = "import"
        const val ALIAS_SEPARATOR = " as "
        const val WILDCARD_SUFFIX = ".*"

        val FORBIDDEN_DISPATCHERS = setOf("IO", "Default", "Main", "Unconfined")

        val FORBIDDEN_DISPATCHER_IMPORTS =
            FORBIDDEN_DISPATCHERS.map { member -> DISPATCHERS_FQ + "." + member }.toSet()
    }
}
