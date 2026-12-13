package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtImportDirective

/**
 * Enforces ARCHITECTURE_RULES wire-format ownership (ENC-710): adapters own
 * wire formats; `:core:application` returns plain typed values. JSON builder
 * entry points (`buildJsonObject`/`buildJsonArray`), the `JsonObject`/
 * `JsonArray` constructors, and `Json.encodeToJsonElement` belong in
 * infrastructure mappers, not use cases. The sanctioned domain exception
 * (tool-parameter encoding in `:core:domain`) is out of scope — this rule
 * covers application main sources only.
 *
 * Matching is name-based (no type resolution), tightened in ENC-712 so it
 * catches the constructor/encoder bypasses without flagging local helpers:
 * a bare callee name only matches when the file imports (or wildcard-imports)
 * the kotlinx.serialization.json member of that name, and `JsonObject`/
 * `JsonArray` type references, imports, and casts for read-side parsing are
 * never flagged — only constructor calls are.
 */
class ForbiddenJsonEncodingInApplication(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = "ForbiddenJsonEncodingInApplication",
            severity = Severity.CodeSmell,
            description =
                "Application code must not build JSON wire formats. " +
                    "Return typed outcomes; infrastructure adapters encode them.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitImportDirective(importDirective: KtImportDirective) {
        super.visitImportDirective(importDirective)
        if (!isApplicationMain(importDirective)) return
        val imported = importDirective.importPath?.pathStr ?: return
        if (imported == "kotlinx.serialization.json.buildJsonObject" ||
            imported == "kotlinx.serialization.json.buildJsonArray"
        ) {
            report(CodeSmell(issue, Entity.from(importDirective), "Application main source must not import `$imported`. Encode wire formats in infrastructure; return typed values here. See contracts/ARCHITECTURE_RULES.md."))
        }
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        if (!isApplicationMain(expression)) return
        val callee = qualifiedCallee(expression) ?: return
        if (isJsonEncodingCall(callee, expression)) {
            report(CodeSmell(issue, Entity.from(expression), "Application code must not call `$callee`. Return a typed outcome and encode it in an infrastructure mapper instead."))
        }
    }

    /**
     * The callee name with any dot-qualified receiver reattached: for
     * `Json.encodeToJsonElement(...)` the call's own callee text is just
     * `encodeToJsonElement`, and the receiver lives on the parent
     * KtDotQualifiedExpression.
     */
    private fun qualifiedCallee(expression: KtCallExpression): String? {
        val callee = expression.calleeExpression?.text?.trim() ?: return null
        val parent = expression.parent
        return if (parent is org.jetbrains.kotlin.psi.KtDotQualifiedExpression &&
            parent.selectorExpression == expression
        ) {
            "${parent.receiverExpression.text.trim()}.$callee"
        } else {
            callee
        }
    }

    private fun isJsonEncodingCall(
        callee: String,
        expression: KtCallExpression,
    ): Boolean {
        // Fully qualified kotlinx forms always match.
        if (callee in JSON_ENCODING_FQ_CALLEES) return true
        // Bare or receiver-qualified forms match only when the file imports
        // (or wildcard-imports) the kotlinx member, so a local helper or a
        // same-named local type is allowed.
        val member =
            when (callee) {
                "JsonObject", "JsonArray", "buildJsonObject", "buildJsonArray", "encodeToJsonElement" -> callee
                "Json.encodeToJsonElement" -> "Json"
                else -> return false
            }
        return importsJsonMember(expression, member)
    }

    private fun importsJsonMember(
        expression: KtCallExpression,
        member: String,
    ): Boolean {
        val imports = expression.containingKtFile.importDirectives
        return imports.any { directive ->
            val fqName = directive.importedFqName?.asString() ?: return@any false
            fqName == "kotlinx.serialization.json.$member" ||
                (directive.isAllUnder && fqName == "kotlinx.serialization.json")
        }
    }

    private fun isApplicationMain(element: org.jetbrains.kotlin.psi.KtElement): Boolean {
        val path = element.containingKtFile.virtualFilePath ?: return false
        return EnclavePathFilters.isApplicationMain(path)
    }

    private companion object {
        val JSON_ENCODING_FQ_CALLEES =
            setOf(
                "kotlinx.serialization.json.JsonObject",
                "kotlinx.serialization.json.JsonArray",
                "kotlinx.serialization.json.Json.encodeToJsonElement",
                "kotlinx.serialization.json.buildJsonObject",
                "kotlinx.serialization.json.buildJsonArray",
            )
    }
}
