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
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtPropertyAccessor
import org.jetbrains.kotlin.psi.psiUtil.parents

/**
 * ENC-782: a kotlinx `Json { ... }` builder allocates a new serializer
 * configuration on every evaluation, so it belongs in exactly one
 * singleton holder per configuration: a top-level property, a property of
 * an `object` declaration, or a companion-object property — in every case
 * with a plain initializer. Allocations inside function bodies, properties
 * of a regular class (one instance per class instance), properties of a
 * local or anonymous object created inside a function, and properties
 * whose custom getter re-evaluates the builder on every access are
 * flagged. Matching is syntax-only (no type resolution), tightened by
 * requiring the file to import `kotlinx.serialization.json.Json` (or the
 * wildcard package import) via the shared [KotlinxJsonImports] helper, so
 * a local type or helper named `Json` is never flagged; a fully-qualified
 * `kotlinx.serialization.json.Json { ... }` call needs no import and is
 * always flagged. Test sources are out of scope (shared
 * [TestPathFilters]): test fixtures may allocate freely.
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
        if (TestPathFilters.isTestSource(path) || EnclavePathFilters.isDetektRulesSource(path)) {
            return
        }

        val callee = qualifiedCallee(expression) ?: return
        if (callee != JSON_SIMPLE_NAME &&
            callee != KOTLINX_JSON_FQ_NAME &&
            !callee.endsWith(JSON_QUALIFIED_SUFFIX)
        ) {
            return
        }
        // Only the builder form `Json { ... }` allocates via a builder
        // lambda; a plain `Json(...)` constructor call is out of scope.
        if (expression.lambdaArguments.isEmpty()) {
            return
        }
        // A fully-qualified kotlinx callee is unambiguous on its own; the
        // simple and package-relative forms match only when the file
        // imports the kotlinx member (shared helper, as in the sibling
        // ForbiddenJsonEncodingInApplication rule).
        if (callee != KOTLINX_JSON_FQ_NAME &&
            !KotlinxJsonImports.importsMember(expression.containingKtFile, JSON_SIMPLE_NAME)
        ) {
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
     * The callee name with any dot-qualified receiver reattached: for
     * `kotlinx.serialization.json.Json { ... }` the call's own callee text
     * is just `Json`, and the receiver lives on the parent
     * KtDotQualifiedExpression (the same reconstruction
     * ForbiddenJsonEncodingInApplication performs).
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

    /**
     * The nearest enclosing declaration decides: a property is sanctioned
     * only when [isSingletonProperty] holds for it; a call with no
     * enclosing property is inline when it sits inside a function or an
     * initializer block, and a call reached through a property's custom
     * getter re-evaluates on every access, so it is always inline.
     */
    private fun isInlineAllocation(expression: KtCallExpression): Boolean {
        for (parent in expression.parents) {
            when (parent) {
                is KtPropertyAccessor -> return true
                is KtProperty -> return !isSingletonProperty(parent)
                is KtFunction, is KtAnonymousInitializer -> return true
                is KtFile -> return false
            }
        }
        return false
    }

    private fun isSingletonProperty(property: KtProperty): Boolean {
        // A custom getter re-evaluates the builder on every access, so
        // even a singleton container does not make the allocation a
        // singleton.
        if (property.getter != null) {
            return false
        }
        val body = property.parent as? KtClassBody ?: return property.parent is KtFile
        val owner = body.parent as? KtObjectDeclaration ?: return false
        // An object declaration created inside a function (a local object)
        // is instantiated per call, and so are its properties; only
        // file-scoped object and companion-object declarations are true
        // singleton holders.
        return owner.parents.none { ancestor -> ancestor is KtFunction || ancestor is KtAnonymousInitializer }
    }

    private companion object {
        const val JSON_SIMPLE_NAME = "Json"
        const val JSON_QUALIFIED_SUFFIX = ".Json"
        const val KOTLINX_JSON_FQ_NAME = "kotlinx.serialization.json.Json"
    }
}
