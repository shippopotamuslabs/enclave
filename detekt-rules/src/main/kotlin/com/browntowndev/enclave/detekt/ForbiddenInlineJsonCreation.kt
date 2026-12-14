package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClassBody
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * ENC-782: a kotlinx `Json { ... }` builder allocates a new serializer
 * configuration on every evaluation, so it belongs in exactly one
 * singleton holder per configuration: a top-level property, a property of
 * an `object` declaration, or a companion-object property. Allocations
 * inside function bodies and properties of a regular class (one instance
 * per class instance) are flagged. Matching is syntax-only (no type
 * resolution), tightened by requiring the file to import
 * `kotlinx.serialization.json.Json` (or the wildcard package import), so a
 * local type or helper named `Json` is never flagged. Test sources are out
 * of scope: test fixtures may allocate freely.
 */
class ForbiddenInlineJsonCreation(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenInlineJsonCreation",
            severity = Severity.CodeSmell,
            description =
                "Do not allocate `Json { ... }` inside a function body or a regular-class " +
                    "property. Hoist it to a top-level, object, or companion-object singleton " +
                    "with the same configuration.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)

        val path = expression.containingKtFile.virtualFilePath ?: return
        if (isTestSource(path) || path.contains("/detekt-rules/")) {
            return
        }

        val callee = expression.calleeExpression?.text?.trim() ?: return
        if (callee != JSON_SIMPLE_NAME && !callee.endsWith(JSON_QUALIFIED_SUFFIX)) {
            return
        }
        // Only the builder form `Json { ... }` allocates via a builder
        // lambda; a plain `Json(...)` constructor call is out of scope.
        if (expression.lambdaArguments.isEmpty()) {
            return
        }
        if (!importsKotlinxJson(expression)) {
            return
        }
        if (!isInlineAllocation(expression)) {
            return
        }

        report(
            CodeSmell(
                issue = issue,
                entity = Entity.from(expression),
                message =
                    "Inline `Json { ... }` allocation. Hoist it to a top-level, object, or " +
                        "companion-object singleton with the identical configuration (ENC-782).",
            ),
        )
    }

    /**
     * The nearest enclosing declaration decides: a property is sanctioned
     * only when its direct container is a file, an object declaration, or a
     * companion object; a call with no enclosing property is inline when it
     * sits inside a function or an initializer block.
     */
    private fun isInlineAllocation(expression: KtCallExpression): Boolean {
        for (parent in expression.parents) {
            when (parent) {
                is KtProperty -> return !isSingletonProperty(parent)
                is KtFunction, is KtAnonymousInitializer -> return true
                is KtFile -> return false
            }
        }
        return false
    }

    private fun isSingletonProperty(property: KtProperty): Boolean {
        val body = property.parent as? KtClassBody ?: return property.parent is KtFile
        return body.parent is KtObjectDeclaration
    }

    private fun importsKotlinxJson(expression: KtCallExpression): Boolean {
        val imports = expression.containingKtFile.importDirectives
        return imports.any { directive ->
            val fqName = directive.importedFqName?.asString() ?: return@any false
            fqName == KOTLINX_JSON_FQ_NAME ||
                (directive.isAllUnder && fqName == KOTLINX_JSON_PACKAGE)
        }
    }

    private fun isTestSource(path: String): Boolean =
        path.contains("/src/test/") ||
            path.contains("/src/androidTest/") ||
            path.contains("/src/screenshotTest/")

    private companion object {
        const val JSON_SIMPLE_NAME = "Json"
        const val JSON_QUALIFIED_SUFFIX = ".Json"
        const val KOTLINX_JSON_FQ_NAME = "kotlinx.serialization.json.Json"
        const val KOTLINX_JSON_PACKAGE = "kotlinx.serialization.json"
    }
}
