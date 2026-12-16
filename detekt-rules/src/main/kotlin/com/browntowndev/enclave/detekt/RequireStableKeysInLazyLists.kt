package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.Debt
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Issue
import io.gitlab.arturbosch.detekt.api.Rule
import io.gitlab.arturbosch.detekt.api.Severity
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtConstantExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtFunctionType
import org.jetbrains.kotlin.psi.KtLambdaExpression
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtNullableType
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtParenthesizedExpression
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtTypeReference
import org.jetbrains.kotlin.psi.KtUserType
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType

/**
 * Lazy lists keep item state by key (ENC-902). `items` and `itemsIndexed`
 * inside a lazy container, or in a lazy-scope receiver, must pass an
 * explicit `key`. A missing argument, a positional content lambda, or a
 * null key (including parenthesized and `as`-cast null) falls back to
 * index identity. Zero allowlist.
 */
class RequireStableKeysInLazyLists(config: Config) : Rule(config) {
    override val issue =
        Issue(
            id = RULE_ID,
            severity = Severity.CodeSmell,
            description =
                "items and itemsIndexed inside lazy containers and lazy-scope " +
                    "receivers must pass an explicit key.",
            debt = Debt.FIVE_MINS,
        )

    override fun visitKtFile(file: KtFile) {
        super.visitKtFile(file)
        val path = file.virtualFilePath ?: return
        if (!EnclavePathFilters.isPresentationComposeMain(path)) return
        val itemNames = itemCallNames(file)
        val containers = lazyContainerNames(file)
        val scopes = scopeNames(file)
        file.collectDescendantsOfType<KtCallExpression>().forEach { call ->
            val name = call.referencedCalleeName() ?: return@forEach
            if (name !in itemNames) return@forEach
            if (!isLazyListCall(call, containers, scopes)) return@forEach
            if (hasStableKey(call)) return@forEach
            report(
                CodeSmell(
                    issue = issue,
                    entity = Entity.from(call),
                    message =
                        "Pass a stable key to `$name`. " +
                            "Lazy lists must not identify items by position (ENC-902).",
                ),
            )
        }
    }

    private fun itemCallNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = ITEM_FQ_NAMES,
            defaultNames = ITEM_NAMES,
            includeDefaultsUnconditionally = true,
        )

    private fun lazyContainerNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = CONTAINER_FQ_NAMES,
            defaultNames = CONTAINER_NAMES,
            includeDefaultsUnconditionally = true,
        )

    private fun scopeNames(file: KtFile): Set<String> =
        ImportDirectiveResolution.localCalleeNames(
            file = file,
            fqNames = SCOPE_FQ_NAMES,
            defaultNames = SCOPE_NAMES,
            includeDefaultsUnconditionally = true,
        )

    private fun isLazyListCall(
        call: KtCallExpression,
        containers: Set<String>,
        scopeNames: Set<String>,
    ): Boolean {
        var current = call.parent
        while (current != null) {
            when (current) {
                is KtCallExpression -> {
                    if (current.referencedCalleeName() in containers) return true
                }
                is KtNamedFunction -> {
                    if (functionUsesScope(current, scopeNames)) return true
                }
                is KtProperty -> {
                    if (referencesScope(current.typeReference, scopeNames)) return true
                }
                is KtParameter -> {
                    if (referencesScope(current.typeReference, scopeNames)) return true
                }
            }
            current = current.parent
        }
        return false
    }

    private fun functionUsesScope(
        function: KtNamedFunction,
        scopeNames: Set<String>,
    ): Boolean {
        if (referencesScope(function.receiverTypeReference, scopeNames)) return true
        return function.valueParameters.any { parameter ->
            referencesScope(parameter.typeReference, scopeNames)
        }
    }

    /**
     * True when [type] is a lazy scope, or a function type whose receiver is.
     * `List<LazyListScope>` does not match: only the outer type or the
     * function receiver counts.
     */
    private fun referencesScope(
        type: KtTypeReference?,
        scopeNames: Set<String>,
    ): Boolean {
        var element = type?.typeElement
        while (element is KtNullableType) {
            element = element.innerType
        }
        return when (element) {
            is KtUserType -> element.referencedName in scopeNames
            is KtFunctionType -> referencesScope(element.receiverTypeReference, scopeNames)
            else -> false
        }
    }

    private fun hasStableKey(call: KtCallExpression): Boolean {
        val named =
            call.valueArguments.firstOrNull { argument ->
                argument.getArgumentName()?.asName?.asString() == "key"
            }
        if (named != null) {
            val expression = named.getArgumentExpression() ?: return false
            return !isNullKey(expression)
        }
        val second = positionalArguments(call).getOrNull(1)?.getArgumentExpression() ?: return false
        return second is KtLambdaExpression && !isNullKey(second)
    }

    private fun positionalArguments(call: KtCallExpression) =
        call.valueArguments.filter { argument ->
            argument.getArgumentName() == null && argument !in call.lambdaArguments
        }

    private fun isNullKey(expression: KtExpression): Boolean {
        var current: KtExpression? = expression
        while (current != null) {
            current =
                when (val node = current) {
                    is KtParenthesizedExpression -> node.expression
                    is KtBinaryExpressionWithTypeRHS ->
                        if (node.operationReference.text == "as" || node.operationReference.text == "as?") {
                            node.left
                        } else {
                            return false
                        }
                    is KtConstantExpression -> return node.text == "null"
                    else -> return false
                }
        }
        return false
    }

    companion object {
        const val RULE_ID = "RequireStableKeysInLazyLists"
        private val ITEM_NAMES = setOf("items", "itemsIndexed")
        private val CONTAINER_NAMES =
            setOf(
                "LazyColumn",
                "LazyRow",
                "LazyVerticalGrid",
                "LazyHorizontalGrid",
                "LazyVerticalStaggeredGrid",
                "LazyHorizontalStaggeredGrid",
            )
        private val SCOPE_NAMES =
            setOf(
                "LazyListScope",
                "LazyGridScope",
                "LazyStaggeredGridScope",
            )
        private val ITEM_FQ_NAMES =
            setOf(
                "androidx.compose.foundation.lazy.items",
                "androidx.compose.foundation.lazy.itemsIndexed",
                "androidx.compose.foundation.lazy.grid.items",
                "androidx.compose.foundation.lazy.grid.itemsIndexed",
                "androidx.compose.foundation.lazy.staggeredgrid.items",
                "androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed",
            )
        private val CONTAINER_FQ_NAMES =
            setOf(
                "androidx.compose.foundation.lazy.LazyColumn",
                "androidx.compose.foundation.lazy.LazyRow",
                "androidx.compose.foundation.lazy.grid.LazyVerticalGrid",
                "androidx.compose.foundation.lazy.grid.LazyHorizontalGrid",
                "androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid",
                "androidx.compose.foundation.lazy.staggeredgrid.LazyHorizontalStaggeredGrid",
            )
        private val SCOPE_FQ_NAMES =
            setOf(
                "androidx.compose.foundation.lazy.LazyListScope",
                "androidx.compose.foundation.lazy.grid.LazyGridScope",
                "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope",
            )
    }
}
